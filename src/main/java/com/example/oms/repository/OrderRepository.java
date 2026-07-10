package com.example.oms.repository;

import com.example.oms.domain.Order;
import com.example.oms.domain.OrderStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {

    /** Single-order fetch for {@code GET /orders/{id}}; eager-fetches items in one query to avoid N+1s. */
    @EntityGraph(attributePaths = "items")
    Optional<Order> findWithItemsById(UUID id);

    /**
     * Fetches an order under a {@code SELECT ... FOR UPDATE} row lock, for the two write
     * paths ({@code updateStatus}, {@code cancelOrder}) that must serialize against both
     * each other and {@link #promoteAllPendingToProcessing}.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o left join fetch o.items where o.id = :id")
    Optional<Order> findWithLockById(@Param("id") UUID id);

    /** Paginated, item-free order summaries for {@code GET /orders?status=...}. */
    Page<Order> findByStatus(OrderStatus status, Pageable pageable);

    /** Paginated order summaries for {@code GET /orders?customerId=...}. */
    Page<Order> findByCustomerId(UUID customerId, Pageable pageable);

    /** Paginated order summaries for {@code GET /orders?status=...&customerId=...}. */
    Page<Order> findByStatusAndCustomerId(OrderStatus status, UUID customerId, Pageable pageable);

    /**
     * Bulk-promotes every {@code PENDING} order in one guarded {@code UPDATE} — never loads
     * entities, so it's not protected by {@link #findWithLockById}'s row lock. The
     * {@code WHERE status = 'PENDING'} guard is what keeps it safe against a concurrent
     * single-order cancel racing this update: whichever commits first wins the row, the
     * loser's WHERE clause simply matches zero rows.
     *
     * @return the number of orders promoted
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Order o set o.status = com.example.oms.domain.OrderStatus.PROCESSING, o.updatedAt = :now
            where o.status = com.example.oms.domain.OrderStatus.PENDING
            """)
    int promoteAllPendingToProcessing(@Param("now") Instant now);
}
