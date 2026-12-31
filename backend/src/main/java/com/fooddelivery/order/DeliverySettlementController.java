package com.fooddelivery.order;


import com.fooddelivery.dispatch.PoolReclaimController;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
public class DeliverySettlementController {

private final JdbcTemplate jdbcTemplate;

    private final PoolReclaimController poolReclaimController;
public DeliverySettlementController(JdbcTemplate jdbcTemplate, PoolReclaimController poolReclaimController) {
    this.jdbcTemplate = jdbcTemplate;
        this.poolReclaimController = poolReclaimController;
}

@PostMapping("/{orderId}/deliver")
@Transactional
public Map<String, Object> deliver(@PathVariable UUID orderId) {
    Map<String, Object> order;
    try {
        order = jdbcTemplate.queryForMap(
                """
                SELECT id, company_id, courier_id, status
                FROM orders
                WHERE id = ?
                FOR UPDATE
                """,
                orderId
        );
    } catch (EmptyResultDataAccessException ex) {
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found");
    }

    String status = String.valueOf(order.get("status"));
    if ("CANCELLED".equals(status)) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Cancelled order cannot be delivered");
    }

    UUID companyId = (UUID) order.get("company_id");
    UUID courierId = (UUID) order.get("courier_id");

    jdbcTemplate.update(
            """
            UPDATE orders
            SET status = 'DELIVERED',
                delivered_at = COALESCE(delivered_at, NOW())
            WHERE id = ?
            """,
            orderId
    );

    if (courierId != null) {
        jdbcTemplate.update(
                "UPDATE couriers SET availability = 'AVAILABLE' WHERE id = ? AND availability <> 'OFFLINE'",
                courierId
        );
    }

    BigDecimal unitFee = jdbcTemplate.queryForObject(
            """
            SELECT COALESCE(
                (SELECT default_fee_per_delivery FROM platform_settings WHERE id = 1),
                0
            )
            """,
            BigDecimal.class
    );

    int inserted = jdbcTemplate.update(
            """
            INSERT INTO platform_fee_events (company_id, order_id, courier_id, unit_fee_try, status, created_at)
            VALUES (?, ?, ?, ?, 'BILLABLE', NOW())
            ON CONFLICT (order_id) DO NOTHING
            """,
            companyId, orderId, courierId, unitFee
    );

        Map<String, Object> reclaimResult = Map.of("reclaimedCount", 0);
    try {
        Map<String, Object> orderMeta = jdbcTemplate.queryForMap(
                "SELECT company_id, restaurant_id FROM orders WHERE id = ?",
                orderId
        );
        UUID reclaimCompanyId = UUID.fromString(String.valueOf(orderMeta.get("company_id")));
        UUID reclaimRestaurantId = UUID.fromString(String.valueOf(orderMeta.get("restaurant_id")));
        reclaimResult = poolReclaimController.executeReclaim(reclaimCompanyId, reclaimRestaurantId);
    } catch (Exception ignored) {
    }
        return Map.of(
            "orderId", orderId,
            "status", "DELIVERED",
            "courierReleased", courierId != null,
            "unitFeeTry", unitFee,
            "feeEventInserted", inserted > 0,
            "poolReclaimed", ((Number) reclaimResult.getOrDefault("reclaimedCount", 0)).intValue() > 0
    );
}
}