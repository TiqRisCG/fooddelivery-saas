package com.fooddelivery.billing;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/fees")
public class FeeVoidController {

    private final JdbcTemplate jdbcTemplate;

    public FeeVoidController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @PostMapping("/{orderId}/void")
    @Transactional
    public Map<String, Object> voidBillableFee(@PathVariable UUID orderId) {
        int updated = jdbcTemplate.update(
                """
                UPDATE platform_fee_events
                SET status = 'VOIDED'
                WHERE order_id = ?
                  AND status = 'BILLABLE'
                """,
                orderId
        );

        if (updated == 0) {
            String currentStatus = jdbcTemplate.query(
                    "SELECT status FROM platform_fee_events WHERE order_id = ?",
                    rs -> rs.next() ? rs.getString("status") : null,
                    orderId
            );
            if (currentStatus == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Fee event not found");
            }
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Fee event cannot be voided from status: " + currentStatus
            );
        }

        return Map.of(
                "orderId", orderId,
                "status", "VOIDED",
                "voidedCount", updated
        );
    }
}
