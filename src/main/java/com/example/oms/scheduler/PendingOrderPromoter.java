package com.example.oms.scheduler;

import com.example.oms.service.OrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(value = "order.promotion.enabled", havingValue = "true", matchIfMissing = true)
public class PendingOrderPromoter {

    private static final Logger log = LoggerFactory.getLogger(PendingOrderPromoter.class);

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
