package com.fooddelivery.courier;

import com.fooddelivery.order.OrderEntity;
import com.fooddelivery.order.OrderRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class AutoDispatchService {

    private static final int DEFAULT_MAX_WAIT_MINUTES = 10;
    private static final int DEFAULT_OVERFLOW_QUEUE_THRESHOLD = 3;

    private final JdbcTemplate jdbcTemplate;
    private final OrderRepository orderRepository;

    public AutoDispatchService(JdbcTemplate jdbcTemplate, OrderRepository orderRepository) {
        this.jdbcTemplate = jdbcTemplate;
        this.orderRepository = orderRepository;
    }

    @Transactional
    public DispatchDecision routeOrder(UUID orderId, int maxWaitMinutes, int overflowThreshold) {
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));

        if ("DELIVERED".equals(order.getStatus()) || "CANCELLED".equals(order.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Order already closed: " + order.getStatus());
        }

        UUID companyId = order.getCompanyId();
        UUID restaurantId = order.getRestaurantId();

        // 1. Dukkan kuryesi musait mi? (Havuz kapali kalir)
        List<UUID> storeCouriers = jdbcTemplate.queryForList(
                """
                SELECT c.id
                FROM couriers c
                JOIN courier_store_assignments csa ON csa.courier_id = c.id
                WHERE c.company_id = ?
                  AND csa.restaurant_id = ?
                  AND c.availability = 'AVAILABLE'
                  AND c.assignment_mode IN ('LOCKED_TO_STORE', 'HYBRID')
                ORDER BY c.last_seen_at DESC NULLS LAST, c.created_at ASC
                FOR UPDATE SKIP LOCKED
                LIMIT 1
                """,
                UUID.class,
                companyId,
                restaurantId
        );

        if (!storeCouriers.isEmpty()) {
            UUID courierId = storeCouriers.get(0);
            order.setCourierId(courierId);
            order.setFulfillmentSource("STORE_COURIER");
            order.setStatus("ASSIGNED_TO_STORE");
            orderRepository.save(order);

            jdbcTemplate.update(
                    "UPDATE couriers SET availability = 'BUSY' WHERE id = ?",
                    courierId
            );

            return new DispatchDecision(order.getId(), "ASSIGNED_TO_STORE", "STORE_COURIER", false, "Dukkan kuryesine atandi; havuz kapali.");
        }

        // 2. Yogunluk / esik kontrolu: bekleyen siparis sayisi veya bekleme suresi
        Integer pendingCount = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM orders
                WHERE restaurant_id = ?
                  AND status IN ('NEW', 'PREPARING', 'POOL_PENDING')
                  AND courier_id IS NULL
                """,
                Integer.class,
                restaurantId
        );

        int queueSize = pendingCount == null ? 0 : pendingCount;
        long ageMinutes = order.getCreatedAt() == null
                ? 0
                : java.time.Duration.between(order.getCreatedAt(), OffsetDateTime.now()).toMinutes();

        boolean surgeTriggered = queueSize >= overflowThreshold || ageMinutes >= maxWaitMinutes;
        if (!surgeTriggered) {
            return new DispatchDecision(order.getId(), order.getStatus(), "STORE_WAIT", false,
                    "Esik asilmadi (bekleyen=" + queueSize + ", sure=" + ageMinutes + "dk); havuz acilmadi.");
        }

        // 3. Yogunlukta havuza ac
        order.setFulfillmentSource("POOL_OVERFLOW");
        order.setStatus("POOL_PENDING");
        order.setPooledAt(OffsetDateTime.now());
        orderRepository.save(order);

        return new DispatchDecision(order.getId(), "POOL_PENDING", "POOL_OVERFLOW", true,
                "Yogunluk esigi asildi; siparis havuza alindi.");
    }

    @Transactional
    @Scheduled(fixedDelayString = "${app.dispatch.reclaim-interval-ms:15000}")
    public int reclaimPooledOrdersWhenStoreCourierFree() {
        List<UUID> freeStoreOrders = jdbcTemplate.queryForList(
                """
                SELECT o.id
                FROM orders o
                WHERE o.status = 'POOL_PENDING'
                  AND o.courier_id IS NULL
                  AND EXISTS (
                      SELECT 1
                      FROM couriers c
                      JOIN courier_store_assignments csa ON csa.courier_id = c.id
                      WHERE c.company_id = o.company_id
                        AND csa.restaurant_id = o.restaurant_id
                        AND c.availability = 'AVAILABLE'
                        AND c.assignment_mode IN ('LOCKED_TO_STORE', 'HYBRID')
                  )
                ORDER BY o.pooled_at ASC NULLS LAST, o.created_at ASC
                """,
                UUID.class
        );

        int reclaimed = 0;
        for (UUID orderId : freeStoreOrders) {
            OrderEntity order = orderRepository.findById(orderId).orElse(null);
            if (order == null || !"POOL_PENDING".equals(order.getStatus()) || order.getCourierId() != null) {
                continue;
            }

            List<UUID> courierIds = jdbcTemplate.queryForList(
                    """
                    SELECT c.id
                    FROM couriers c
                    JOIN courier_store_assignments csa ON csa.courier_id = c.id
                    WHERE c.company_id = ?
                      AND csa.restaurant_id = ?
                      AND c.availability = 'AVAILABLE'
                      AND c.assignment_mode IN ('LOCKED_TO_STORE', 'HYBRID')
                    ORDER BY c.last_seen_at DESC NULLS LAST
                    FOR UPDATE SKIP LOCKED
                    LIMIT 1
                    """,
                    UUID.class,
                    order.getCompanyId(),
                    order.getRestaurantId()
            );

            if (courierIds.isEmpty()) {
                continue;
            }

            UUID courierId = courierIds.get(0);
            order.setCourierId(courierId);
            order.setFulfillmentSource("STORE_RECLAIMED");
            order.setStatus("ASSIGNED_TO_STORE");
            order.setPooledAt(null);
            orderRepository.save(order);

            jdbcTemplate.update("UPDATE couriers SET availability = 'BUSY' WHERE id = ?", courierId);
            reclaimed++;
        }
        return reclaimed;
    }

    public record DispatchDecision(
            UUID orderId,
            String status,
            String fulfillmentSource,
            boolean poolOpened,
            String reason
    ) {}

    public int defaultMaxWaitMinutes() {
        return DEFAULT_MAX_WAIT_MINUTES;
    }

    public int defaultOverflowQueueThreshold() {
        return DEFAULT_OVERFLOW_QUEUE_THRESHOLD;
    }
}