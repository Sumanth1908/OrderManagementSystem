# Order Management System

A REST API for creating, tracking, and managing customer orders — built with Java 21 and Spring Boot 3.

## Features

- Create an order with multiple line items
- Fetch order details by ID
- List orders, optionally filtered by status, with pagination
- Update order status through a forward-only state machine (`PENDING → PROCESSING → SHIPPED → DELIVERED`)
- Cancel an order, but only while it's still `PENDING`
- A background job automatically promotes `PENDING` orders to `PROCESSING` every 5 minutes
- `GET /orders/{id}` is cached in Redis so repeated status lookups skip the database
- Order creation publishes an `OrderCreated` event to Kafka via a transactional outbox (at-least-once delivery, producer only)

## Prerequisites

- Java 21
- Docker (for PostgreSQL, Redis, and Kafka via `docker-compose`, and for running the integration tests, which use Testcontainers)
- No local Maven install needed — this project ships the Maven Wrapper (`./mvnw`)

## Quickstart

```bash
docker compose up -d --wait
./mvnw spring-boot:run
```

The API is now available at `http://localhost:8080/api/v1/orders`.

Interactive API docs (Swagger UI): **http://localhost:8080/swagger-ui.html**
Raw OpenAPI spec: `http://localhost:8080/v3/api-docs`

## Architecture

```mermaid
flowchart TB
    Client(["Client"])

    subgraph App["Spring Boot Application"]
        Controller["OrderController"]
        Handler["GlobalExceptionHandler"]
        Service["OrderService"]
        CacheMgr["LoggingCacheManager<br/>(Redis-backed cache)"]
        Repo["OrderRepository"]
        OutboxRepo["OutboxEventRepository"]
        Promoter["PendingOrderPromoter<br/>@Scheduled, every 5m"]
        Publisher["OutboxEventPublisher<br/>@Scheduled, every 5s"]
    end

    Postgres[("PostgreSQL<br/>orders, order_items,<br/>outbox_events")]
    Redis[("Redis<br/>orders cache")]
    Kafka[["Kafka<br/>order-events topic"]]

    Client -->|HTTP| Controller
    Controller --> Service
    Controller -.->|on exception| Handler
    Controller <-->|get / evict| CacheMgr
    CacheMgr <--> Redis
    Service --> Repo
    Service --> OutboxRepo
    Repo --> Postgres
    OutboxRepo --> Postgres
    Promoter --> Service
    Publisher --> OutboxRepo
    Publisher -->|publish| Kafka
```

**Layers**, top to bottom: `controllers` (HTTP, request/response DTOs, caching annotations) → `service` (transaction boundaries, orchestration, pessimistic locking) → `domain` (the `Order` aggregate — the state machine lives here, not in the service) → `repository` / `events` (Spring Data JPA persistence). `exceptions` holds both the exception types and the single `@RestControllerAdvice` that maps them to RFC 9457 responses. `scheduler` holds the two background jobs, which call into `OrderService` exactly like the controller does — they're just triggered by a clock instead of an HTTP request, so the state machine and locking rules apply to them identically.

### Order status state machine

```mermaid
stateDiagram-v2
    [*] --> PENDING : create order
    PENDING --> PROCESSING : PUT /status or scheduled promotion
    PENDING --> CANCELLED : POST /cancel
    PROCESSING --> SHIPPED : PUT /status
    SHIPPED --> DELIVERED : PUT /status
    DELIVERED --> [*]
    CANCELLED --> [*]
```

Enforced entirely in `OrderStatus.ALLOWED_TRANSITIONS` and `Order.transitionTo` / `Order.cancel` — the service and controller never branch on status themselves, so no code path (including the scheduler) can bypass the state machine. `PUT /status` re-sending the current status is a no-op, not an error; every other disallowed move (skipping a stage, going backward, or targeting `CANCELLED` directly) is rejected with `409`.

## API Reference

Base path: `/api/v1/orders`. All error responses are `application/problem+json` (RFC 9457).

| Method & Path | Description |
|---|---|
| `POST /orders` | Create an order |
| `GET /orders/{id}` | Fetch a single order (with items) |
| `GET /orders?status=&customerId=&page=&size=&sort=` | List orders, optionally filtered by status and/or customer, paginated |
| `PUT /orders/{id}/status` | Move an order to a new status |
| `POST /orders/{id}/cancel` | Cancel an order (only from `PENDING`) |

### Create an order

```bash
curl -X POST http://localhost:8080/api/v1/orders \
  -H "Content-Type: application/json" \
  -d '{
        "customerId": "11111111-1111-1111-1111-111111111111",
        "items": [
          {"productId": "22222222-2222-2222-2222-222222222222", "productName": "Widget", "quantity": 2, "unitPrice": 10.00}
        ]
      }'
```

Returns `201 Created`, a `Location: /api/v1/orders/{id}` header, and the created order (`status: PENDING`, server-computed `totalAmount`).

### Get an order

```bash
curl http://localhost:8080/api/v1/orders/{id}
```

`404` if the order doesn't exist:

```json
{
  "type": "about:blank",
  "title": "Order not found",
  "status": 404,
  "detail": "Order not found: 33333333-...",
  "orderId": "33333333-..."
}
```

### List orders

```bash
curl "http://localhost:8080/api/v1/orders?status=PENDING&page=0&size=20"
curl "http://localhost:8080/api/v1/orders?customerId=11111111-1111-1111-1111-111111111111"
curl "http://localhost:8080/api/v1/orders?status=PENDING&customerId=11111111-1111-1111-1111-111111111111"
```

`status` and `customerId` are both optional and can be combined — omit either (or both) to leave that dimension unfiltered. Returns a page envelope of order **summaries** (no line items — fetch `GET /orders/{id}` for those):

```json
{
  "content": [{"id": "...", "customerId": "...", "status": "PENDING", "totalAmount": 20.00, "createdAt": "..."}],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1
}
```

Default sort is `createdAt,desc`; page size defaults to 20 and is capped at 100.

### Update status

```bash
curl -X PUT http://localhost:8080/api/v1/orders/{id}/status \
  -H "Content-Type: application/json" \
  -d '{"status": "PROCESSING"}'
```

`PUT` is idempotent: sending the order's **current** status again returns `200` unchanged (a no-op), rather than an error. Any other disallowed target (skipping a stage, moving backward, or targeting `CANCELLED`) returns `409`:

```json
{
  "title": "Invalid status transition",
  "status": 409,
  "detail": "Cannot transition order ... from PENDING to SHIPPED",
  "orderId": "...",
  "currentStatus": "PENDING",
  "requestedStatus": "SHIPPED"
}
```

### Cancel an order

```bash
curl -X POST http://localhost:8080/api/v1/orders/{id}/cancel
```

Only works while the order is `PENDING`. Unlike `PUT /status`, this is **not** idempotent — cancelling twice returns `409` on the second call:

```json
{
  "title": "Order cannot be cancelled",
  "status": 409,
  "detail": "Order ... cannot be cancelled while in status CANCELLED",
  "orderId": "...",
  "currentStatus": "CANCELLED"
}
```

## Sequence Diagrams

Every HTTP endpoint plus both background jobs, at the level of detail of the actual code (which repository call, which lock, which cache operation) — not just the happy path.

### Creating an order

`POST /orders` stays fully synchronous — the client gets the real, persisted order back immediately. The outbox write happens in the same DB transaction as the order insert, but publishing to Kafka is entirely decoupled and happens after the response has already been returned.

```mermaid
sequenceDiagram
    actor Client
    participant Controller as OrderController
    participant Service as OrderService
    participant DB as Postgres
    participant Publisher as OutboxEventPublisher
    participant Kafka

    Client->>Controller: POST /orders
    Controller->>Service: createOrder(customerId, items)
    activate Service
    Note over Service,DB: single DB transaction
    Service->>DB: INSERT order (+ items)
    Service->>DB: INSERT outbox_events row (published_at = null)
    DB-->>Service: commit
    deactivate Service
    Service-->>Controller: Order (PENDING, computed total)
    Controller-->>Client: 201 Created + Location + OrderResponse
    Note over Client,Kafka: response already returned — everything below happens async

    loop every order.outbox.interval-ms (default 5s)
        Publisher->>DB: SELECT unpublished outbox rows (LIMIT batch-size)
        DB-->>Publisher: pending rows
        Publisher->>Kafka: send(order-events, key=orderId, value=OrderCreatedEvent JSON)
        Kafka-->>Publisher: ack
        Publisher->>DB: UPDATE published_at
    end
```

### Get an order (cache hit vs. miss)

`GET /orders/{id}` is the only cached endpoint. `@Cacheable`'s AOP proxy intercepts the call *before* `OrderController.getOrder`'s body runs — on a hit, the controller method (and everything below it) never executes at all, which is why cache visibility has to be logged at the `Cache` level (`LoggingCache`), not inside the controller.

```mermaid
sequenceDiagram
    actor Client
    participant Proxy as Spring AOP Proxy (@Cacheable)
    participant Cache as LoggingCache (orders)
    participant Redis
    participant Controller as OrderController.getOrder
    participant Service as OrderService
    participant DB as Postgres

    Client->>Proxy: GET /orders/{id}
    Proxy->>Cache: get(id)
    Cache->>Redis: GET orders::{id}

    alt cache hit
        Redis-->>Cache: cached JSON
        Cache-->>Proxy: HIT — ValueWrapper(OrderResponse)
        Note over Controller: controller method body never runs
        Proxy-->>Client: 200 OK + OrderResponse
    else cache miss
        Redis-->>Cache: nil
        Cache-->>Proxy: MISS
        Proxy->>Controller: invoke getOrder(id)
        Controller->>Service: getOrder(id)
        Service->>DB: SELECT order + items (@EntityGraph)
        DB-->>Service: Order
        Service-->>Controller: Order
        Controller-->>Proxy: OrderResponse
        Proxy->>Cache: put(id, OrderResponse)
        Cache->>Redis: SET orders::{id} (TTL = order.cache.orders-ttl-seconds)
        Proxy-->>Client: 200 OK + OrderResponse
    end
```

`orderRepository.findWithItemsById(id)` returning empty short-circuits this into `OrderNotFoundException` → `GlobalExceptionHandler` → `404`, same as every other lookup-by-id path below.

### Listing orders

Never cached — see [Order caching](#order-caching) for why. Always returns item-free `OrderSummary` DTOs, so this is a single query with no risk of N+1s regardless of page size. `status` and `customerId` are independent optional filters — `OrderService.listOrders` picks one of four `OrderRepository` queries depending on which are present, rather than building the WHERE clause dynamically.

```mermaid
sequenceDiagram
    actor Client
    participant Controller as OrderController
    participant Service as OrderService
    participant DB as Postgres

    Client->>Controller: GET /orders?status=&customerId=&page=&size=&sort=
    Controller->>Service: listOrders(status, customerId, pageable)
    alt status and customerId both provided
        Service->>DB: SELECT ... WHERE status = ? AND customer_id = ? LIMIT/OFFSET (+ COUNT)
    else status only
        Service->>DB: SELECT ... WHERE status = ? LIMIT/OFFSET (+ COUNT)
    else customerId only
        Service->>DB: SELECT ... WHERE customer_id = ? LIMIT/OFFSET (+ COUNT)
    else no filters
        Service->>DB: SELECT ... LIMIT/OFFSET (+ COUNT)
    end
    DB-->>Service: Page<Order> (no items loaded)
    Service-->>Controller: Page<Order>
    Controller-->>Client: 200 OK + PageResponse<OrderSummary>
```

### Updating status

The pessimistic row lock (`SELECT ... FOR UPDATE`) is what makes this safe against a concurrent cancel or against the scheduler's bulk promotion running at the same instant — whichever transaction gets the lock first, the other waits, then re-evaluates against the now-current status.

```mermaid
sequenceDiagram
    actor Client
    participant Controller as OrderController
    participant Service as OrderService
    participant DB as Postgres
    participant Cache as Redis Cache
    participant Handler as GlobalExceptionHandler

    Client->>Controller: PUT /orders/{id}/status {status: target}
    Controller->>Service: updateStatus(id, target)
    Service->>DB: SELECT ... FOR UPDATE
    DB-->>Service: Order row (locked)

    alt order not found
        Service-->>Handler: OrderNotFoundException
        Handler-->>Client: 404 Problem Detail
    else target not a legal next status
        Service->>Service: Order.transitionTo() throws
        Service-->>Handler: InvalidStatusTransitionException
        Handler-->>Client: 409 Problem Detail
    else target == current status (no-op) or a legal forward move
        Service->>Service: Order.transitionTo() updates status
        Service-->>Controller: Order
        Controller->>Cache: evict(id)
        Controller-->>Client: 200 OK + OrderResponse
    end
```

### Cancelling an order

Same lock as update-status, but `Order.cancel` is **not** idempotent — cancelling an already-`CANCELLED` (or otherwise non-`PENDING`) order is a `409`, not a silent no-op.

```mermaid
sequenceDiagram
    actor Client
    participant Controller as OrderController
    participant Service as OrderService
    participant DB as Postgres
    participant Cache as Redis Cache
    participant Handler as GlobalExceptionHandler

    Client->>Controller: POST /orders/{id}/cancel
    Controller->>Service: cancelOrder(id)
    Service->>DB: SELECT ... FOR UPDATE
    DB-->>Service: Order row (locked)

    alt order not found
        Service-->>Handler: OrderNotFoundException
        Handler-->>Client: 404 Problem Detail
    else order is not PENDING (incl. already CANCELLED)
        Service->>Service: Order.cancel() throws
        Service-->>Handler: OrderNotCancellableException
        Handler-->>Client: 409 Problem Detail
    else order is PENDING
        Service->>Service: Order.cancel() sets CANCELLED
        Service-->>Controller: Order
        Controller->>Cache: evict(id)
        Controller-->>Client: 200 OK + OrderResponse
    end
```

### Background: pending-order promotion

Runs independently of any request. The guarded `UPDATE ... WHERE status = 'PENDING'` — not a per-row lock — is what keeps this safe against a concurrent cancel: whichever write commits first wins the row, the other's `WHERE` clause simply matches zero rows.

```mermaid
sequenceDiagram
    participant Promoter as PendingOrderPromoter
    participant Service as OrderService
    participant DB as Postgres
    participant Cache as Redis Cache

    loop every order.promotion.interval-ms (default 5m)
        Promoter->>Service: promotePendingOrders()
        Service->>DB: UPDATE orders SET status='PROCESSING' WHERE status='PENDING'
        DB-->>Service: rows updated
        Service->>Cache: evict all entries (orders cache)
        Service-->>Promoter: count
        Promoter->>Promoter: log "Promoted N order(s)"
    end
```

The cache is evicted wholesale (`allEntries = true`) rather than by key, since the bulk `UPDATE` doesn't know which specific order IDs it touched.

### Background: outbox event publishing

The other half of order creation's transactional outbox — see "Creating an order" above for how a row gets into `outbox_events` in the first place. This gives Kafka **at-least-once** delivery: a crash between a successful send and the `UPDATE published_at` committing can redeliver an event, which is why downstream consumers must be idempotent.

```mermaid
sequenceDiagram
    participant Publisher as OutboxEventPublisher
    participant DB as Postgres
    participant Kafka

    loop every order.outbox.interval-ms (default 5s)
        Publisher->>DB: SELECT unpublished outbox_events (LIMIT batch-size)
        DB-->>Publisher: pending rows, oldest first
        loop each pending row
            Publisher->>Kafka: send(order-events, key=aggregateId, value=payload)
            alt publish succeeds
                Kafka-->>Publisher: ack
                Publisher->>DB: UPDATE published_at
            else publish fails
                Publisher->>Publisher: log warning — row stays unpublished, retried next tick
            end
        end
        Publisher->>Publisher: log "Published X of Y pending outbox event(s)"
    end
```

## Background promotion job

Every 5 minutes, a scheduled job promotes any order still in `PENDING` to `PROCESSING` via a single guarded SQL update (`WHERE status = 'PENDING'`), which is what keeps it safe against a concurrent cancel. Configurable via:

```yaml
order:
  promotion:
    enabled: true       # set false to disable
    interval-ms: 300000 # 5 minutes
```

## Order caching

`GET /orders/{id}` is cached in Redis (cache name `orders`, key = order id) so repeated status lookups don't hit Postgres. The cache is populated as an `OrderResponse` DTO, not the JPA entity, so there's no risk of serializing lazy proxies or the `OrderItem -> Order` back-reference.

The cache is invalidated on every write path:
- `PUT /orders/{id}/status` and `POST /orders/{id}/cancel` evict that order's entry after a successful transition.
- The background promotion job (below) evicts the entire cache each run, since its single bulk `UPDATE` doesn't know which specific order IDs it touched.

Entries also expire after a TTL as a safety net (`order.cache.orders-ttl-seconds`, default 600s). List endpoints (`GET /orders`) are not cached — pagination results churn too quickly for caching to help, and staleness there is more visible to clients.

## Order creation events

Creating an order (`POST /orders`) also publishes an `OrderCreated` event to the Kafka topic `order-events`, using the transactional outbox pattern: an outbox row is written in the same database transaction as the order itself, so the two can never diverge — a failed order creation never produces a phantom event, and a successfully created order's event is never silently lost even if Kafka is briefly unavailable. A separate scheduled job polls unpublished outbox rows and publishes them, retrying on the next tick if a publish attempt fails.

This gives **at-least-once** delivery — a downstream consumer may occasionally see the same event twice (e.g. if the app crashes between a successful Kafka send and marking the row published) and should be idempotent. `POST /orders` itself is unaffected by any of this: it remains fully synchronous and returns the same `201` response as before.

This repository only produces events — no Kafka consumer is included; downstream systems are expected to consume from `order-events` independently.

See "Creating an order" and "Background: outbox event publishing" under [Sequence Diagrams](#sequence-diagrams) for the full flow, from the DB transaction through the async Kafka publish.

Configurable via:

```yaml
order:
  outbox:
    enabled: true       # set false to disable the publisher (outbox rows still get written, just never published)
    interval-ms: 5000   # how often to poll for unpublished events
    batch-size: 100      # max events published per poll tick
```

## Configuration for other environments

`src/main/resources/application.yml` is the single config file, shipped in the jar with local-dev defaults matching `docker-compose.yml`. For any other environment, override individual keys with environment variables rather than editing or duplicating this file — Spring Boot's relaxed binding maps them onto the same properties (e.g. `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_PASSWORD`, `SPRING_DATA_REDIS_HOST`) and they take precedence over `application.yml` automatically, no code changes needed. This is the natural fit for a Kubernetes deployment: a ConfigMap/Secret feeds environment variables into the pod spec, no external config file or volume mount required.

## Running tests

```bash
./mvnw test    # unit + web-slice tests — fast, no Docker required
./mvnw verify  # adds Testcontainers-backed repository/integration/scheduler tests — requires Docker
```

## Architecture notes

- **Domain-owned state machine** — allowed transitions live in the `OrderStatus` enum and are enforced by `Order.transitionTo`/`Order.cancel`, not by the service or controller, so no code path (including the scheduler) can bypass them.
- **No `@Version` optimistic locking** — the scheduler's bulk `UPDATE ... WHERE status = 'PENDING'` never touches a version column, so a version check would be silently unenforced against it. Instead, single-order writes (`PUT /status`, `POST /cancel`) take a `SELECT ... FOR UPDATE` row lock, which correctly serializes against both each other and the bulk update.
- **`spring.jpa.open-in-view=false`** — `GET /orders/{id}` explicitly fetches items via `@EntityGraph`; the list endpoint returns item-free summaries to avoid N+1 queries or in-memory pagination.

## Documented assumptions

The brief lists four statuses (`PENDING`, `PROCESSING`, `SHIPPED`, `DELIVERED`) but also requires cancellation. Assumptions made to resolve ambiguities:

- **A fifth status, `CANCELLED`,** was added — terminal, reachable only from `PENDING`, only via `POST /cancel`. This preserves the order's history instead of deleting it, so `GET /orders/{id}` keeps working after cancellation.
- **`PUT /status` is idempotent** (resending the current status is a `200` no-op); **`cancel` is not** (re-cancelling is a `409`) — cancel is a one-way command, not a resource replacement.
- **Transitions are forward and adjacent-only** — no skipping stages, no moving backward, and `CANCELLED` cannot be set via `PUT /status` (only via the dedicated cancel endpoint).
- **Pagination was added** to the list endpoint even though the brief says "list all orders" — an unbounded list endpoint doesn't scale. Default page size 20, capped at 100.
- **Client-supplied prices are trusted** — there's no product catalog to validate against in this exercise; the server still computes `totalAmount` itself so at least that arithmetic can't be spoofed by the client.
- **No minimum dwell time in `PENDING`** — "every 5 minutes" is a fixed application-tick; an order created 1 second before a tick is promoted almost immediately. Adding `AND created_at < :cutoff` to the scheduler's query is the one-line extension if a minimum age is required.
- **Single implicit currency** — no currency field; out of scope for this exercise.
- **Duplicate `productId` values within one order** are accepted as separate line items rather than merged or rejected.
- **Single application instance is assumed** for the scheduler. Running multiple instances is harmless (the guarded update is idempotent — a second concurrent run just matches 0 rows), but a real deployment that needs exactly-once execution across replicas would add a distributed lock (e.g. [ShedLock](https://github.com/lukas-krecan/ShedLock)).
