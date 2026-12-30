package com.fooddelivery.courier;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

@Service
public class CashLedgerService {

    private static final Set<String> ALLOWED_TYPES = Set.of(
            "COLLECTED_CASH",
            "COLLECTED_POS",
            "HANDOVER_TO_COMPANY",
            "ADJUSTMENT"
    );

    private final JdbcTemplate jdbcTemplate;

    public CashLedgerService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public CashLedgerEntryResponse recordEntry(CashLedgerRequest req) {
        String type = req.entryType().trim().toUpperCase();
        if (!ALLOWED_TYPES.contains(type)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid entryType: " + type);
        }

        if (req.orderId() != null && ("COLLECTED_CASH".equals(type) || "COLLECTED_POS".equals(type))) {
            Integer existing = jdbcTemplate.queryForObject(
                    """
                    SELECT COUNT(*)
                    FROM cash_ledger
                    WHERE company_id = ?
                      AND order_id = ?
                      AND entry_type = ?
                    """,
                    Integer.class,
                    req.companyId(),
                    req.orderId(),
                    type
            );
            if (existing != null && existing > 0) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Ledger entry already exists for orderId=" + req.orderId() + " and entryType=" + type
                );
            }
        }

        UUID id = jdbcTemplate.queryForObject(
                """
                INSERT INTO cash_ledger (company_id, courier_id, order_id, entry_type, amount, note)
                VALUES (?, ?, ?, ?, ?, ?)
                RETURNING id
                """,
                UUID.class,
                req.companyId(),
                req.courierId(),
                req.orderId(),
                type,
                req.amount(),
                req.note()
        );

        return new CashLedgerEntryResponse(id, req.companyId(), req.courierId(), type, req.amount());
    }

    public CashLedgerSummary getCourierCashSummary(UUID companyId, UUID courierId) {
        BigDecimal cashOnHand = jdbcTemplate.queryForObject(
                """
                SELECT COALESCE(SUM(
                    CASE
                        WHEN entry_type = 'COLLECTED_CASH' THEN amount
                        WHEN entry_type = 'HANDOVER_TO_COMPANY' THEN -amount
                        WHEN entry_type = 'ADJUSTMENT' THEN amount
                        ELSE 0
                    END
                ), 0.00)
                FROM cash_ledger
                WHERE company_id = ? AND courier_id = ?
                """,
                BigDecimal.class,
                companyId,
                courierId
        );

        BigDecimal posTotal = jdbcTemplate.queryForObject(
                """
                SELECT COALESCE(SUM(amount), 0.00)
                FROM cash_ledger
                WHERE company_id = ? AND courier_id = ? AND entry_type = 'COLLECTED_POS'
                """,
                BigDecimal.class,
                companyId,
                courierId
        );

        return new CashLedgerSummary(
                companyId,
                courierId,
                cashOnHand == null ? BigDecimal.ZERO : cashOnHand,
                posTotal == null ? BigDecimal.ZERO : posTotal
        );
    }
}