package com.fooddelivery.courier;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/dispatch")
public class AutoEvaluateController {

    private final JdbcTemplate jdbcTemplate;

    public AutoEvaluateController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @PostMapping("/evaluate")
    @Transactional
    public Map<String, Object> evaluate(
            @RequestParam UUID companyId,
            @RequestParam UUID restaurantId
    ) {
        var policies = jdbcTemplate.queryForList(
                """
                SELECT max_ready_wait_minutes, backlog_order_threshold, auto_pool_enabled
                FROM restaurant_dispatch_policies
                WHERE company_id = ? AND restaurant_id = ?
                """,
                companyId, restaurantId
        );

        if (policies.isEmpty()) {
            return Map.of("evaluated", false, "reason", "POLICY_NOT_FOUND", "movedToPoolCount", 0);
        }

        Map<String, Object> p = policies.get(0);
        boolean enabled = Boolean.TRUE.equals(p.get("auto_pool_enabled"));
        if (!enabled) {
            return Map.of("evaluated", true, "autoPoolEnabled", false, "movedToPoolCount", 0);
        }

        int maxWait = ((Number) p.get("max_ready_wait_minutes")).intValue();
        int threshold = ((Number) p.get("backlog_order_threshold")).intValue();

        int backlogCount = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM orders
                WHERE company_id = ?
                  AND restaurant_id = ?
                  AND status IN ('NEW', 'READY', 'POOL_PENDING')
                """,
                Integer.class,
                companyId, restaurantId
        );

        int moved = 0;
        if (backlogCount >= threshold) {
            moved += jdbcTemplate.update(
                    """
                    UPDATE orders
                    SET courier_id = NULL,
                        status = 'POOL_PENDING',
                        fulfillment_source = 'POOL_OVERFLOW',
                        pooled_at = COALESCE(pooled_at, NOW())
                    WHERE company_id = ?
                      AND restaurant_id = ?
                      AND status IN ('NEW', 'READY')
                      AND courier_id IS NULL
                    """,
                    companyId, restaurantId
            );
        }

        moved += jdbcTemplate.update(
                """
                UPDATE orders
                SET courier_id = NULL,
                    status = 'POOL_PENDING',
                    fulfillment_source = 'POOL_OVERFLOW',
                    pooled_at = COALESCE(pooled_at, NOW())
                WHERE company_id = ?
                  AND restaurant_id = ?
                  AND status IN ('NEW', 'READY')
                  AND courier_id IS NULL
                  AND EXTRACT(EPOCH FROM (NOW() - created_at)) / 60.0 >= ?
                """,
                companyId, restaurantId, maxWait
        );

        return Map.of(
                "evaluated", true,
                "autoPoolEnabled", true,
                "backlogCount", backlogCount,
                "backlogThreshold", threshold,
                "maxReadyWaitMinutes", maxWait,
                "movedToPoolCount", moved
        );
    }
}
