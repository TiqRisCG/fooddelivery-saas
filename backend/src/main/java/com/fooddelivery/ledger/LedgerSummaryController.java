package com.fooddelivery.ledger;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/ledger")
public class LedgerSummaryController {

private final JdbcTemplate jdbcTemplate;

public LedgerSummaryController(JdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
}

@GetMapping("/summary")
public Map<String, Object> summary(@RequestParam UUID companyId) {
    BigDecimal totalAmount = jdbcTemplate.queryForObject(
            "SELECT COALESCE(SUM(amount), 0) FROM cash_ledger WHERE company_id = ?",
            BigDecimal.class,
            companyId
    );

    var byType = jdbcTemplate.queryForList(
            "SELECT entry_type, COUNT(*)::int AS entry_count, COALESCE(SUM(amount), 0) AS total_amount " +
            "FROM cash_ledger WHERE company_id = ? GROUP BY entry_type ORDER BY entry_type",
            companyId
    );

    var byCourier = jdbcTemplate.queryForList(
            "SELECT courier_id, COUNT(*)::int AS entry_count, COALESCE(SUM(amount), 0) AS total_amount " +
            "FROM cash_ledger WHERE company_id = ? GROUP BY courier_id ORDER BY total_amount DESC LIMIT 20",
            companyId
    );

    Map<String, Object> response = new LinkedHashMap<>();
    response.put("companyId", companyId);
    response.put("totalAmount", totalAmount != null ? totalAmount : BigDecimal.ZERO);
    response.put("byEntryType", byType);
    response.put("byCourier", byCourier);
    return response;
}
}