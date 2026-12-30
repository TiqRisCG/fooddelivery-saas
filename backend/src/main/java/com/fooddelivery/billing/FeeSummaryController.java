package com.fooddelivery.billing;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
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
    String sql = """
            SELECT status, COUNT(*) AS cnt, COALESCE(SUM(unit_fee_try), 0) AS total_try
            FROM platform_fee_events
            WHERE company_id = ?
            GROUP BY status
            """;
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, companyId);

    Map<String, Object> byStatus = new LinkedHashMap<>();
    long totalCount = 0;
    BigDecimal totalTry = BigDecimal.ZERO;

    for (var row : rows) {
        String status = String.valueOf(row.get("status"));
        long cnt = ((Number) row.get("cnt")).longValue();
        BigDecimal sum = (BigDecimal) row.get("total_try");
        byStatus.put(status, Map.of("count", cnt, "totalTry", sum));
        totalCount += cnt;
        totalTry = totalTry.add(sum);
    }

    Map<String, Object> resp = new LinkedHashMap<>();
    resp.put("companyId", companyId);
    if (restaurantId != null) {
        resp.put("restaurantId", restaurantId);
    }
    resp.put("totalCount", totalCount);
    resp.put("totalTry", totalTry);
    resp.put("byStatus", byStatus);
    return resp;
}
}
