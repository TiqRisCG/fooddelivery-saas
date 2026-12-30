package com.fooddelivery.dispatch;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/dispatch")
public class PoolReclaimController {

private final JdbcTemplate jdbcTemplate;

public PoolReclaimController(JdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
}

@PostMapping("/reclaim-if-free")
@Transactional
public Map<String, Object> reclaimIfFree(
        @RequestParam UUID companyId,
        @RequestParam UUID restaurantId
) {
    return executeReclaim(companyId, restaurantId);
}

@Transactional
public Map<String, Object> executeReclaim(UUID companyId, UUID restaurantId) {
    Boolean reclaimFlag = jdbcTemplate.query(
            """
            SELECT reclaim_when_store_courier_free
            FROM restaurant_dispatch_policies
            WHERE company_id = ? AND restaurant_id = ?
            """,
            rs -> rs.next() ? rs.getBoolean("reclaim_when_store_courier_free") : false,
            companyId, restaurantId
    );

    boolean reclaimEnabled = Boolean.TRUE.equals(reclaimFlag);

    Integer busyCouriers = jdbcTemplate.queryForObject(
            """
            SELECT COUNT(DISTINCT courier_id)
            FROM orders
            WHERE company_id = ?
              AND restaurant_id = ?
              AND courier_id IS NOT NULL
              AND status IN ('ASSIGNED_FROM_POOL', 'PICKED_UP')
            """,
            Integer.class,
            companyId, restaurantId
    );

    int busyCount = busyCouriers != null ? busyCouriers : 0;
    int reclaimedCount = 0;
    UUID assignedCourierId = null;

    if (reclaimEnabled && busyCount == 0) {
        List<UUID> freeCouriers = jdbcTemplate.query(
                """
                SELECT c.id
                FROM couriers c
                WHERE c.company_id = ?
                  AND c.availability = 'AVAILABLE' AND c.assignment_mode IN ('LOCKED_TO_STORE', 'HYBRID')
                  AND NOT EXISTS (
                      SELECT 1
                      FROM orders o
                      WHERE o.courier_id = c.id
                        AND o.status IN ('ASSIGNED_FROM_POOL', 'PICKED_UP')
                  )
                ORDER BY c.last_seen_at DESC NULLS LAST, c.created_at ASC
                LIMIT 1
                """,
                (rs, rowNum) -> UUID.fromString(rs.getString("id")),
                companyId
        );

        if (!freeCouriers.isEmpty()) {
            assignedCourierId = freeCouriers.get(0);

            List<UUID> poolOrders = jdbcTemplate.query(
                    """
                    SELECT id
                    FROM orders
                    WHERE company_id = ?
                      AND restaurant_id = ?
                      AND status = 'POOL_PENDING'
                    ORDER BY pooled_at ASC NULLS LAST, created_at ASC
                    LIMIT 1
                    """,
                    (rs, rowNum) -> UUID.fromString(rs.getString("id")),
                    companyId, restaurantId
            );

            if (!poolOrders.isEmpty()) {
                UUID orderId = poolOrders.get(0);
                reclaimedCount = jdbcTemplate.update(
                        """
                        UPDATE orders
                        SET status = 'ASSIGNED_FROM_POOL',
                            courier_id = ?,
                            pooled_at = NULL
                        WHERE id = ?
                          AND status = 'POOL_PENDING'
                        """,
                        assignedCourierId, orderId
                );
            }
        }
    }

    return Map.of(
            "companyId", companyId,
            "restaurantId", restaurantId,
            "reclaimEnabled", reclaimEnabled,
            "busyCouriers", busyCount,
            "assignedCourierId", assignedCourierId != null ? assignedCourierId : "",
            "reclaimedCount", reclaimedCount
    );
}
}