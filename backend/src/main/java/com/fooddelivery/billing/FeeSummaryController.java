package com.fooddelivery.billing;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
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
public Map<String, Object> summary(@RequestParam UUID companyId) {
    var rows = jdbcTemplate.queryForList(
            """
            SELECT status, COUNT(*) AS cnt, COALESCE(SUM(unit_fee_try), 0) AS total_try
            FROM platform_fee_events
            WHERE company_id = ?
            GROUP BY status
            """,
            companyId
    );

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

    return Map.of(
            "companyId", companyId,
            "totalCount", totalCount,
            "totalTry", totalTry,
            "byStatus", byStatus
    );
}
}