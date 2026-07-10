package com.example.oms.scheduler;

import com.example.oms.service.OrderService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Background job that force-promotes every still-{@code PENDING} order to {@code PROCESSING}
 * on a fixed schedule (default every 5 minutes), so orders don't sit in {@code PENDING}
 * forever when nothing else moves them forward. Disable via {@code order.promotion.enabled}.
 * Orthogonal to the outbox/Kafka event pipeline — this job mutates status directly via
 * {@link OrderService#promotePendingOrders} and is not itself event-driven.
 */
@Slf4j
@Component
@ConditionalOnProperty(value = "order.promotion.enabled", havingValue = "true", matchIfMissing = true)
public class PendingOrderPromoter {

    private final OrderService orderService;

    public PendingOrderPromoter(OrderService orderService) {
        this.orderService = orderService;
    }

    @Scheduled(fixedDelayString = "${order.promotion.interval-ms:300000}")
    public void promotePendingOrders() {
        int promoted = orderService.promotePendingOrders();
        log.info("Promoted {} order(s) from PENDING to PROCESSING", promoted);
    }
}
