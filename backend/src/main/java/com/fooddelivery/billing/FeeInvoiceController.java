package com.fooddelivery.billing;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/fees")
public class FeeInvoiceController {

    private final JdbcTemplate jdbcTemplate;

    public FeeInvoiceController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @PostMapping("/invoice")
    @Transactional
    public Map<String, Object> invoiceBillable(@RequestParam UUID companyId) {
        int updated = jdbcTemplate.update(
                """
                UPDATE platform_fee_events
                SET status = 'INVOICED'
                WHERE company_id = ?
                  AND status = 'BILLABLE'
                """,
                companyId
        );

        return Map.of(
                "companyId", companyId,
                "invoicedCount", updated
        );
    }
}