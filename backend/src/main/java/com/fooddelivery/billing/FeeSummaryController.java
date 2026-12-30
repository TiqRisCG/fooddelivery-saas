package com.fooddelivery.billing;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/fees")
public class FeeSummaryController {

private final JdbcTemplate jdbcTemplate;

public FeeSummaryController(JdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
}

@GetMapping("/summary")
public Map<String, Object> summary(
        @RequestParam UUID companyId,
        @RequestParam(required = false) UUID restaurantId
) {
    StringBuilder statusSql = new StringBuilder("""
            SELECT e.status, COUNT(*) AS cnt, COALESCE(SUM(e.unit_fee_try), 0) AS total_try
            FROM platform_fee_events e
            LEFT JOIN orders o ON o.id = e.order_id
            WHERE e.company_id = ?
            """);
    List<Object> statusParams = new ArrayList<>();
    statusParams.add(companyId);

    if (restaurantId != null) {
        statusSql.append(" AND o.restaurant_id = ?");
        statusParams.add(restaurantId);
    }
    statusSql.append(" GROUP BY e.status");

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(statusSql.toString(), statusParams.toArray());

    Map<String, Object> byStatus = new LinkedHashMap<>();
    long totalCount = 0;
    BigDecimal totalTry = BigDecimal.ZERO;

    for (var row : rows) {
        String status = String.valueOf(row.get("status"));
        long cnt = ((Number) row.get("cnt")).longValue();
        BigDecimal sum = (BigDecimal) row.get("total_try");
        byStatus.put(status, Map.of("count", cnt, "totalTry", sum));
        if (!"VOIDED".equalsIgnoreCase(status)) {
            totalCount += cnt;
            totalTry = totalTry.add(sum);
        }
    }

    StringBuilder restSql = new StringBuilder("""
            SELECT o.restaurant_id, COUNT(*) AS cnt, COALESCE(SUM(e.unit_fee_try), 0) AS total_try
            FROM platform_fee_events e
            LEFT JOIN orders o ON o.id = e.order_id
            WHERE e.company_id = ?
            AND e.status <> 'VOIDED'
            """);
    List<Object> restParams = new ArrayList<>();
    restParams.add(companyId);

    if (restaurantId != null) {
        restSql.append(" AND o.restaurant_id = ?");
        restParams.add(restaurantId);
    }
    restSql.append(" GROUP BY o.restaurant_id ORDER BY total_try DESC");

    List<Map<String, Object>> restRows = jdbcTemplate.queryForList(restSql.toString(), restParams.toArray());
    List<Map<String, Object>> byRestaurant = new ArrayList<>();
    for (var row : restRows) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("restaurantId", row.get("restaurant_id"));
        item.put("count", ((Number) row.get("cnt")).longValue());
        item.put("totalTry", row.get("total_try"));
        byRestaurant.add(item);
    }

    Map<String, Object> resp = new LinkedHashMap<>();
    resp.put("companyId", companyId);
    if (restaurantId != null) {
        resp.put("restaurantId", restaurantId);
    }
    resp.put("totalCount", totalCount);
    resp.put("totalTry", totalTry);
    resp.put("byStatus", byStatus);
    resp.put("byRestaurant", byRestaurant);
    return resp;
}
}
