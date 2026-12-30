package com.fooddelivery.courier;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/dispatch")
public class DispatchPolicyController {

private final JdbcTemplate jdbcTemplate;

public DispatchPolicyController(JdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
}

public record PolicyRequest(
        UUID companyId,
        UUID restaurantId,
        int maxReadyWaitMinutes,
        int backlogOrderThreshold,
        boolean autoPoolEnabled,
        boolean reclaimWhenStoreCourierFree
) {}

@GetMapping("/policies")
public Map<String, Object> getPolicy(@RequestParam UUID companyId, @RequestParam UUID restaurantId) {
    return jdbcTemplate.queryForMap(
            """
            SELECT company_id, restaurant_id, max_ready_wait_minutes,
                   backlog_order_threshold, auto_pool_enabled,
                   reclaim_when_store_courier_free, updated_at
            FROM restaurant_dispatch_policies
            WHERE company_id = ? AND restaurant_id = ?
            """,
            companyId, restaurantId
    );
}

@PutMapping("/policies")
public Map<String, Object> upsertPolicy(@RequestBody PolicyRequest req) {
    jdbcTemplate.update(
            """
            INSERT INTO restaurant_dispatch_policies (
                company_id, restaurant_id, max_ready_wait_minutes,
                backlog_order_threshold, auto_pool_enabled, reclaim_when_store_courier_free, updated_at
            )
            VALUES (?, ?, ?, ?, ?, ?, NOW())
            ON CONFLICT (company_id, restaurant_id) DO UPDATE SET
                max_ready_wait_minutes = EXCLUDED.max_ready_wait_minutes,
                backlog_order_threshold = EXCLUDED.backlog_order_threshold,
                auto_pool_enabled = EXCLUDED.auto_pool_enabled,
                reclaim_when_store_courier_free = EXCLUDED.reclaim_when_store_courier_free,
                updated_at = NOW()
            """,
            req.companyId(), req.restaurantId(), req.maxReadyWaitMinutes(),
            req.backlogOrderThreshold(), req.autoPoolEnabled(), req.reclaimWhenStoreCourierFree()
    );
    return getPolicy(req.companyId(), req.restaurantId());
}

@PostMapping("/couriers/{courierId}/breakdown")
public Map<String, Object> handleBreakdown(
        @PathVariable UUID courierId,
        @RequestParam(defaultValue = "MOTOR_ARIZASI") String reason
) {
    jdbcTemplate.update(
            "UPDATE couriers SET availability = 'OFFLINE' WHERE id = ?",
            courierId
    );

    int movedOrders = jdbcTemplate.update(
            """
            UPDATE orders
            SET courier_id = NULL,
                status = 'POOL_PENDING',
                fulfillment_source = 'POOL_OVERFLOW',
                pooled_at = NOW()
            WHERE courier_id = ?
              AND status NOT IN ('DELIVERED', 'CANCELLED')
            """,
            courierId
    );

    return Map.of(
            "courierId", courierId,
            "reason", reason,
            "movedToPoolCount", movedOrders
    );
}
}