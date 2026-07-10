# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Commands

```bash
docker compose up -d --wait     # start PostgreSQL + Redis + Kafka (also required for Testcontainers-backed tests)
./mvnw spring-boot:run           # run the app -> http://localhost:8080/api/v1/orders

./mvnw test                      # unit + web-slice tests only, no Docker required
./mvnw verify                    # also runs *IT.java integration tests via Testcontainers, requires Docker

./mvnw test -Dtest=OrderTest                          # single unit test class
./mvnw test -Dtest=OrderTest#cancel_fromPending_movesToCancelled   # single test method
./mvnw verify -Dit.test=OrderLifecycleIT              # single integration test class
```

Swagger UI: `http://localhost:8080/swagger-ui.html`. OpenAPI spec: `/v3/api-docs`.

No local Maven install is required — always use `./mvnw`.

## Architecture

Standard layered Spring Boot app: `controllers` → `service` → `repository` → `domain`, with DTOs in their own `dto` package, plus a `scheduler` package for the background job. `exceptions` holds every exception type (`OrderNotFoundException`, `InvalidStatusTransitionException`, `OrderNotCancellableException`) alongside `GlobalExceptionHandler`, the single `@RestControllerAdvice` that maps them to RFC 9457 responses — `domain` itself only holds the aggregate model (`Order`, `OrderItem`, `OrderStatus`). Package-by-layer, not package-by-feature, since there's only one aggregate (`Order`).

**The state machine lives in the domain, not the service.** `OrderStatus.ALLOWED_TRANSITIONS` defines legal moves; `Order.transitionTo`/`Order.cancel` are the only methods that mutate `status`, and they throw (`InvalidStatusTransitionException`, `OrderNotCancellableException`) rather than let an illegal transition through. `OrderService` never checks status itself — it just calls into the entity. Any new state-changing operation should follow this pattern (add the transition to the enum's map, add/extend a domain method) rather than adding conditional logic to the service or controller.

Status flow: `PENDING → PROCESSING → SHIPPED → DELIVERED` (forward, adjacent-only, no skipping). `CANCELLED` is a fifth terminal status reachable only from `PENDING`, only via `cancel()` — never via the generic status-update path. `PUT /status` re-sending the current status is a no-op (200); `cancel()` on an already-terminal order throws (409, not idempotent).

**Concurrency control is split by write path, not `@Version`:**
- Single-order writes (`updateStatus`, `cancelOrder` in `OrderService`) go through `OrderRepository.findWithLockById`, a `SELECT ... FOR UPDATE` pessimistic lock.
- The scheduler's bulk promotion (`PendingOrderPromoter` → `OrderService.promotePendingOrders` → `OrderRepository.promoteAllPendingToProcessing`) is a single guarded UPDATE (`WHERE status = 'PENDING'`) that never loads entities.
- These two paths correctly serialize against each other because the guard is a WHERE clause, not a version column — a `@Version` field would NOT be touched by the bulk UPDATE and would silently defeat optimistic locking. Don't add one without changing this approach.

**Time is injected, not read directly.** Every timestamp (`Order.createdAt`/`updatedAt`, the scheduler's promotion timestamp) comes from a `Clock` bean (`ClockConfig`, `Clock.systemUTC()`), not `Instant.now()`/`new Date()`. This is what makes time-dependent behavior testable — tests can substitute a fixed or offset `Clock`. Keep using the injected `Clock` for any new time-dependent code.

**Read paths are shaped to avoid N+1s and avoid depending on Hibernate's session in the view layer** (`spring.jpa.open-in-view=false`): `GET /orders/{id}` uses `@EntityGraph(attributePaths = "items")` to eager-fetch items in one query; `GET /orders` (list/pagination) returns `OrderSummary` DTOs with no items at all, so pagination never has to deal with a collection join.

**Errors are RFC 9457 `application/problem+json`**, centralized in `GlobalExceptionHandler` (`@RestControllerAdvice`). Each domain exception carries the fields needed for the problem detail (e.g. `orderId`, `currentStatus`, `requestedStatus`) — when adding a new domain exception, follow that pattern (exception carries structured context, handler maps it to a `ProblemDetail` with a specific title/status) rather than handling it ad hoc in the controller.

**Money is `BigDecimal`.** `totalAmount` is always server-computed from line items (`Order.computeTotal`) — client-supplied prices are trusted for input but never trusted for the total, so total spoofing isn't possible even though there's no product catalog to validate unit prices against.

Schema is managed by Flyway (`src/main/resources/db/migration`), with `ddl-auto: validate` — Hibernate never auto-generates DDL. New columns/tables require a new `V{n}__description.sql` migration.

**`GET /orders/{id}` is Redis-cached, deliberately scoped to that one endpoint** (`OrderController`, `@Cacheable`/`@CacheEvict(cacheNames = CacheConfig.ORDERS_CACHE)`; cache manager wired in `CacheConfig`). It caches the `OrderResponse` DTO, never the `Order` entity — `OrderItem` holds a back-reference to `Order`, so serializing the entity graph would recurse infinitely. Every write path evicts: `updateStatus`/`cancelOrder` evict by id; `OrderService.promotePendingOrders` evicts the whole cache (`allEntries = true`) since its bulk UPDATE doesn't know which ids it touched. `GET /orders` (the paginated list) is intentionally *not* cached — a single order's status change can invalidate any list page across any status/sort/page combination, so precise eviction isn't possible and cache-wide invalidation on every write would likely cost more than it saves. Don't add list-endpoint caching without re-deriving that tradeoff.

**Order creation publishes an `OrderCreated` event via the transactional outbox pattern, not a direct post-commit Kafka publish.** `OrderService.createOrder` inserts an `OutboxEvent` row (`com.example.oms.events`) in the same `@Transactional` method — and therefore the same DB transaction — as the `Order` insert, so the two are atomic: either both commit or both roll back, eliminating the dual-write failure mode where a direct `KafkaTemplate.send()` after `save()` could succeed while the DB transaction later fails (or vice versa). A separate scheduled job, `OutboxEventPublisher` (`scheduler` package, sibling to `PendingOrderPromoter`), polls `outbox_events WHERE published_at IS NULL` on a short interval (`order.outbox.interval-ms`, default 5s) and publishes each to the `order-events` Kafka topic (key = order id, value = the pre-serialized `OrderCreatedEvent` JSON payload stored at insert time), marking `published_at` after each successful send. This gives at-least-once delivery — a crash between the Kafka ack and the `published_at` update can redeliver an event, which downstream consumers must tolerate, but no committed order is ever silently missing its event, and no rolled-back order ever phantom-publishes one. `POST /orders` itself stays fully synchronous (writes to Postgres in the request thread, returns `201` immediately, same contract as before) — the outbox adds resilience without changing the API or making creation async. Status updates, cancellation, and all GET endpoints deliberately do not go through this pattern — they depend on current order state, and async'ing them would either reopen the race the pessimistic lock closes or turn a synchronous `409` into something the client has to poll for. This repository is a **producer only**; no Kafka consumer is built here.

### Testing structure

- `src/test/.../domain`, `.../service`, `.../controllers` — plain unit/web-slice tests (`OrderTest`, `OrderStatusTest`, `OrderServiceTest`, `OrderControllerTest`), no Spring context or only a sliced one, run by `./mvnw test`.
- `src/test/.../repository`, `.../integration`, `.../scheduler` — `*IT.java` tests extending `AbstractIntegrationTest`, which boots real `postgres:16-alpine`, `redis:7-alpine`, and `apache/kafka-native` Testcontainers via `@ServiceConnection` (all three start for every `*IT` test regardless of whether that specific test needs Kafka/Redis, since Testcontainers starts every `@Container` field in the shared base class). These are excluded from `./mvnw test` (surefire) and only run under `./mvnw verify` (failsafe), and require Docker.
- Integration tests disable the background promoter (`@TestPropertySource(properties = "order.promotion.enabled=false")`) so it doesn't race with the test's own assertions, and clean the `orders` table before/after each test.

## Documented assumptions (from README)

These resolve ambiguities in the original brief — check them before "fixing" what looks like inconsistent behavior:

- `PUT /status` is idempotent (resending current status is a 200 no-op); `cancel` is not (re-cancelling is 409).
- Transitions are forward/adjacent-only; `CANCELLED` is unreachable via `PUT /status`.
- Duplicate `productId` values within one order are kept as separate line items, not merged.
- No minimum dwell time in `PENDING` before promotion — it's a fixed 5-minute tick, not an age check.
- Single application instance is assumed for the scheduler; multi-instance is safe (the guarded UPDATE just matches 0 rows on a second concurrent run) but not exactly-once.