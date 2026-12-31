package com.fooddelivery.ledger;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/reports")
public class LedgerReportController {

    private final JdbcTemplate jdbcTemplate;

    public LedgerReportController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

@GetMapping("/courier-reconciliation")
public Map<String, Object> courierReconciliation(
        @RequestParam UUID companyId,
        @RequestParam(defaultValue = "false") boolean onlyDiscrepancies
) {
    String havingClause = onlyDiscrepancies
            ? """
              HAVING COALESCE(SUM(CASE WHEN entry_type = 'ADJUSTMENT' THEN amount ELSE 0 END), 0) <> 0
                  OR COALESCE(SUM(CASE WHEN entry_type = 'COLLECTED_CASH' THEN amount
                                       WHEN entry_type = 'HANDOVER_TO_COMPANY' THEN -amount
                                       ELSE 0 END), 0) <> 0
              """
            : "";

    var rows = jdbcTemplate.queryForList(
            """
            SELECT courier_id,
                   COALESCE(SUM(CASE WHEN entry_type = 'COLLECTED_CASH' THEN amount ELSE 0 END), 0) AS collected_cash,
                   COALESCE(SUM(CASE WHEN entry_type = 'COLLECTED_POS' THEN amount ELSE 0 END), 0) AS collected_pos,
                   COALESCE(SUM(CASE WHEN entry_type = 'HANDOVER_TO_COMPANY' THEN amount ELSE 0 END), 0) AS handed_over,
                   COALESCE(SUM(CASE WHEN entry_type = 'ADJUSTMENT' THEN amount ELSE 0 END), 0) AS adjustments,
                   COALESCE(SUM(CASE WHEN entry_type = 'COLLECTED_CASH' THEN amount
                                      WHEN entry_type = 'HANDOVER_TO_COMPANY' THEN -amount
                                      ELSE 0 END), 0) AS cash_on_hand,
                   COALESCE(SUM(CASE WHEN entry_type = 'COLLECTED_CASH' THEN amount
                                      WHEN entry_type = 'HANDOVER_TO_COMPANY' THEN -amount
                                      WHEN entry_type = 'ADJUSTMENT' THEN amount
                                      ELSE 0 END), 0) AS net_balance,
                   COALESCE(SUM(CASE WHEN entry_type = 'ADJUSTMENT' THEN amount ELSE 0 END), 0) <> 0 AS has_adjustment_diff
            FROM cash_ledger
            WHERE company_id = ?
            GROUP BY courier_id
            """ + havingClause + """
            ORDER BY net_balance DESC, courier_id
            """,
            companyId
    );
    return Map.of("companyId", companyId, "onlyDiscrepancies", onlyDiscrepancies, "couriers", rows);
}
    @GetMapping("/courier-settlement")
    public Map<String, Object> courierSettlement(@RequestParam UUID companyId) {
        var rows = jdbcTemplate.queryForList(
                """
                SELECT courier_id,
                       COALESCE(SUM(CASE WHEN entry_type = 'COLLECTED_CASH' THEN amount ELSE 0 END), 0) AS collected_cash,
                       COALESCE(SUM(CASE WHEN entry_type = 'HANDOVER_TO_COMPANY' THEN amount ELSE 0 END), 0) AS handed_over,
                       COALESCE(SUM(CASE WHEN entry_type = 'COLLECTED_CASH' THEN amount
                                          WHEN entry_type = 'HANDOVER_TO_COMPANY' THEN -amount
                                          ELSE 0 END), 0) AS due_to_store
                FROM cash_ledger
                WHERE company_id = ?
                GROUP BY courier_id
                ORDER BY due_to_store DESC
                """,
                companyId
        );
        return Map.of("companyId", companyId, "couriers", rows);
    }

    @GetMapping("/packages")
    public Map<String, Object> packages(@RequestParam UUID companyId) {
        var rows = jdbcTemplate.queryForList(
                """
                SELECT restaurant_id,
                       COUNT(*) FILTER (WHERE created_at >= date_trunc('day', NOW()))::int AS today_count,
                       COUNT(*) FILTER (WHERE created_at >= date_trunc('week', NOW()))::int AS weekly_count,
                       COUNT(*) FILTER (WHERE created_at >= date_trunc('month', NOW()))::int AS monthly_count
                FROM orders
                WHERE company_id = ?
                GROUP BY restaurant_id
                ORDER BY today_count DESC
                """,
                companyId
        );
        return Map.of("companyId", companyId, "restaurants", rows);
    }

    @GetMapping("/payout-policies")
    public Object getPolicies(@RequestParam UUID companyId) {
        var rows = jdbcTemplate.queryForList(
                "SELECT target_type, billing_cycle, rate_amount, updated_at FROM payout_policies WHERE company_id = ? ORDER BY target_type",
                companyId
        );
        return rows;
    }

    @PutMapping("/payout-policies")
    public Map<String, Object> upsertPolicy(
            @RequestParam UUID companyId,
            @RequestParam String targetType,
            @RequestParam String billingCycle,
            @RequestParam BigDecimal rateAmount
    ) {
        jdbcTemplate.update(
                """
                INSERT INTO payout_policies (company_id, target_type, billing_cycle, rate_amount, updated_at)
                VALUES (?, ?, ?, ?, NOW())
                ON CONFLICT (company_id, target_type)
                DO UPDATE SET billing_cycle = EXCLUDED.billing_cycle,
                              rate_amount = EXCLUDED.rate_amount,
                              updated_at = NOW()
                """,
                companyId,
                targetType.toUpperCase(Locale.ROOT),
                billingCycle.toUpperCase(Locale.ROOT),
                rateAmount
        );
        return Map.of(
                "saved", true,
                "companyId", companyId,
                "targetType", targetType,
                "billingCycle", billingCycle,
                "rateAmount", rateAmount
        );
    }

@GetMapping("/payout-estimates")
public Map<String, Object> payoutEstimates(@RequestParam UUID companyId) {
    var policies = jdbcTemplate.queryForList(
            """
            SELECT target_type, billing_cycle, rate_amount
            FROM payout_policies
            WHERE company_id = ?
            """,
            companyId
    );

    var packages = jdbcTemplate.queryForList(
            """
            SELECT restaurant_id,
                   COUNT(*) FILTER (WHERE created_at >= date_trunc('day', NOW()))::int AS today_count,
                   COUNT(*) FILTER (WHERE created_at >= date_trunc('week', NOW()))::int AS weekly_count,
                   COUNT(*) FILTER (WHERE created_at >= date_trunc('month', NOW()))::int AS monthly_count
            FROM orders
            WHERE company_id = ?
            GROUP BY restaurant_id
            ORDER BY restaurant_id
            """,
            companyId
    );

    return Map.of(
            "companyId", companyId,
            "policies", policies,
            "restaurants", packages
    );
}
}