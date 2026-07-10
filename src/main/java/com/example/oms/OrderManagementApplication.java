package com.example.oms;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entry point. {@code @EnableScheduling} activates the two background jobs in the
 * {@code scheduler} package: {@link com.example.oms.scheduler.PendingOrderPromoter} and
 * {@link com.example.oms.scheduler.OutboxEventPublisher}.
 */
@SpringBootApplication
@EnableScheduling
public class OrderManagementApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrderManagementApplication.class, args);
    }
}
