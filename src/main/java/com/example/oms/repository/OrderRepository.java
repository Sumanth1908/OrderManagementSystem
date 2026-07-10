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

    @EntityGraph(attributePaths = "items")
    Optional<Order> findWithItemsById(UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o left join fetch o.items where o.id = :id")
    Optional<Order> findWithLockById(@Param("id") UUID id);

    Page<Order> findByStatus(OrderStatus status, Pageable pageable);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Order o set o.status = com.example.oms.domain.OrderStatus.PROCESSING, o.updatedAt = :now
            where o.status = com.example.oms.domain.OrderStatus.PENDING
            """)
    int promoteAllPendingToProcessing(@Param("now") Instant now);
}
