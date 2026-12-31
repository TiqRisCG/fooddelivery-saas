package com.fooddelivery.ledger;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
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

    private List<Map<String, Object>> fetchReconciliationRows(UUID companyId, boolean onlyDiscrepancies) {
    String havingClause = onlyDiscrepancies
            ? """
              HAVING COALESCE(SUM(CASE WHEN entry_type = 'ADJUSTMENT' THEN amount ELSE 0 END), 0) <> 0
                  OR COALESCE(SUM(CASE WHEN entry_type = 'COLLECTED_CASH' THEN amount
                                       WHEN entry_type = 'HANDOVER_TO_COMPANY' THEN -amount
                                       ELSE 0 END), 0) <> 0
              """
            : "";

    return jdbcTemplate.queryForList(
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
}

@GetMapping("/courier-reconciliation")
public Map<String, Object> courierReconciliation(
        @RequestParam UUID companyId,
        @RequestParam(defaultValue = "false") boolean onlyDiscrepancies
) {
        List<Map<String, Object>> rows = fetchReconciliationRows(companyId, onlyDiscrepancies);
    return Map.of("companyId", companyId, "onlyDiscrepancies", onlyDiscrepancies, "couriers", rows);
}

@GetMapping(value = "/courier-reconciliation/export", produces = "text/csv; charset=UTF-8")
public ResponseEntity<String> exportCourierReconciliation(
        @RequestParam UUID companyId,
        @RequestParam(defaultValue = "false") boolean onlyDiscrepancies
) {
        List<Map<String, Object>> rows = fetchReconciliationRows(companyId, onlyDiscrepancies);
    StringBuilder csv = new StringBuilder();
    csv.append("courier_id,collected_cash,collected_pos,handed_over,adjustments,cash_on_hand,net_balance,has_adjustment_diff\n");
    for (Map<String, Object> row : rows) {
        csv.append(row.get("courier_id")).append(',')
           .append(row.get("collected_cash")).append(',')
           .append(row.get("collected_pos")).append(',')
           .append(row.get("handed_over")).append(',')
           .append(row.get("adjustments")).append(',')
           .append(row.get("cash_on_hand")).append(',')
           .append(row.get("net_balance")).append(',')
           .append(row.get("has_adjustment_diff")).append('\n');
    }
    String fileName = onlyDiscrepancies
            ? "courier-reconciliation-discrepancies.csv"
            : "courier-reconciliation.csv";
    return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fileName + "\"")
            .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
            .body(csv.toString());
}

@GetMapping("/courier-settlement")
public Map<String, Object> courierSettlement(@RequestParam UUID companyId) {
    var rows = jdbcTemplate.queryForList(
            """
            SELECT courier_id,
                   COALESCE(SUM(CASE WHEN entry_type = 'COLLECTED_CASH' THEN amount ELSE 0 END), 0) AS collected_cash,
                   COALESCE(SUM(CASE WHEN entry_type = 'COLLECTED_POS' THEN amount ELSE 0 END), 0) AS collected_pos,
                   COALESCE(SUM(CASE WHEN entry_type = 'HANDOVER_TO_COMPANY' THEN amount ELSE 0 END), 0) AS handed_over,
                   COALESCE(SUM(CASE WHEN entry_type = 'ADJUSTMENT' THEN amount ELSE 0 END), 0) AS adjustments,
                   COALESCE(SUM(CASE WHEN entry_type = 'COLLECTED_CASH' THEN amount
                                      WHEN entry_type = 'HANDOVER_TO_COMPANY' THEN -amount
                                      ELSE 0 END), 0) AS due_to_store,
                   COALESCE(SUM(CASE WHEN entry_type = 'COLLECTED_CASH' THEN amount
                                      WHEN entry_type = 'HANDOVER_TO_COMPANY' THEN -amount
                                      WHEN entry_type = 'ADJUSTMENT' THEN amount
                                      ELSE 0 END), 0) AS net_balance
            FROM cash_ledger
            WHERE company_id = ?
            GROUP BY courier_id
            ORDER BY due_to_store DESC, courier_id
            """,
            companyId
    );
    return Map.of("companyId", companyId, "couriers", rows);
}

@GetMapping(value = "/courier-settlement/export", produces = "text/csv; charset=UTF-8")
public ResponseEntity<String> exportCourierSettlement(@RequestParam UUID companyId) {
    var rows = jdbcTemplate.queryForList(
            """
            SELECT courier_id,
                   COALESCE(SUM(CASE WHEN entry_type = 'COLLECTED_CASH' THEN amount ELSE 0 END), 0) AS collected_cash,
                   COALESCE(SUM(CASE WHEN entry_type = 'COLLECTED_POS' THEN amount ELSE 0 END), 0) AS collected_pos,
                   COALESCE(SUM(CASE WHEN entry_type = 'HANDOVER_TO_COMPANY' THEN amount ELSE 0 END), 0) AS handed_over,
                   COALESCE(SUM(CASE WHEN entry_type = 'ADJUSTMENT' THEN amount ELSE 0 END), 0) AS adjustments,
                   COALESCE(SUM(CASE WHEN entry_type = 'COLLECTED_CASH' THEN amount
                                      WHEN entry_type = 'HANDOVER_TO_COMPANY' THEN -amount
                                      ELSE 0 END), 0) AS due_to_store,
                   COALESCE(SUM(CASE WHEN entry_type = 'COLLECTED_CASH' THEN amount
                                      WHEN entry_type = 'HANDOVER_TO_COMPANY' THEN -amount
                                      WHEN entry_type = 'ADJUSTMENT' THEN amount
                                      ELSE 0 END), 0) AS net_balance
            FROM cash_ledger
            WHERE company_id = ?
            GROUP BY courier_id
            ORDER BY due_to_store DESC, courier_id
            """,
            companyId
    );

    StringBuilder csv = new StringBuilder();
    csv.append("courier_id,collected_cash,collected_pos,handed_over,adjustments,due_to_store,net_balance\n");
    for (var row : rows) {
        csv.append(row.get("courier_id")).append(',')
           .append(row.get("collected_cash")).append(',')
           .append(row.get("collected_pos")).append(',')
           .append(row.get("handed_over")).append(',')
           .append(row.get("adjustments")).append(',')
           .append(row.get("due_to_store")).append(',')
           .append(row.get("net_balance")).append('\n');
    }

    return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"courier-settlement.csv\"")
            .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
            .body(csv.toString());
}

@GetMapping(value = "/courier-settlement/export", produces = "text/csv; charset=UTF-8")
public ResponseEntity<String> exportCourierSettlement(@RequestParam UUID companyId) {
    List> rows = jdbcTemplate.queryForList(
            """
            SELECT courier_id,
                   COALESCE(SUM(CASE WHEN entry_type = 'COLLECTED_CASH' THEN amount ELSE 0 END), 0) AS collected_cash,
                   COALESCE(SUM(CASE WHEN entry_type = 'COLLECTED_POS' THEN amount ELSE 0 END), 0) AS collected_pos,
                   COALESCE(SUM(CASE WHEN entry_type = 'HANDOVER_TO_COMPANY' THEN amount ELSE 0 END), 0) AS handed_over,
                   COALESCE(SUM(CASE WHEN entry_type = 'ADJUSTMENT' THEN amount ELSE 0 END), 0) AS adjustments,
                   COALESCE(SUM(CASE WHEN entry_type = 'COLLECTED_CASH' THEN amount
                                      WHEN entry_type = 'HANDOVER_TO_COMPANY' THEN -amount
                                      ELSE 0 END), 0) AS due_to_store,
                   COALESCE(SUM(CASE WHEN entry_type = 'COLLECTED_CASH' THEN amount
                                      WHEN entry_type = 'HANDOVER_TO_COMPANY' THEN -amount
                                      WHEN entry_type = 'ADJUSTMENT' THEN amount
                                      ELSE 0 END), 0) AS net_balance
            FROM cash_ledger
            WHERE company_id = ?
            GROUP BY courier_id
            ORDER BY due_to_store DESC, courier_id
            """,
            companyId
    );

    StringBuilder csv = new StringBuilder();
    csv.append("courier_id,collected_cash,collected_pos,handed_over,adjustments,due_to_store,net_balance\n");
    for (Map<String, Object> row : rows) {
        csv.append(row.get("courier_id")).append(',')
           .append(row.get("collected_cash")).append(',')
           .append(row.get("collected_pos")).append(',')
           .append(row.get("handed_over")).append(',')
           .append(row.get("adjustments")).append(',')
           .append(row.get("due_to_store")).append(',')
           .append(row.get("net_balance")).append('\n');
    }

    return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"courier-settlement.csv\"")
            .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
            .body(csv.toString());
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
    return jdbcTemplate.queryForList(
            "SELECT target_type, billing_cycle, rate_amount, updated_at FROM payout_policies WHERE company_id = ? ORDER BY target_type",
            companyId
    );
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

    int totalToday = 0;
    int totalWeekly = 0;
    int totalMonthly = 0;
    for (Map<String, Object> row : packages) {
        totalToday += ((Number) row.getOrDefault("today_count", 0)).intValue();
        totalWeekly += ((Number) row.getOrDefault("weekly_count", 0)).intValue();
        totalMonthly += ((Number) row.getOrDefault("monthly_count", 0)).intValue();
    }

    BigDecimal courierRate = policies.stream()
            .filter(p -> "COURIER".equalsIgnoreCase(String.valueOf(p.get("target_type"))))
            .map(p -> p.get("rate_amount"))
            .filter(BigDecimal.class::isInstance)
            .map(BigDecimal.class::cast)
            .findFirst()
            .orElse(BigDecimal.ZERO);

    BigDecimal restaurantRate = policies.stream()
            .filter(p -> "RESTAURANT".equalsIgnoreCase(String.valueOf(p.get("target_type"))))
            .map(p -> p.get("rate_amount"))
            .filter(BigDecimal.class::isInstance)
            .map(BigDecimal.class::cast)
            .findFirst()
            .orElse(BigDecimal.ZERO);

    BigDecimal estimatedCourierMonthlyPayout = courierRate.multiply(BigDecimal.valueOf(totalMonthly));
    BigDecimal estimatedRestaurantMonthlyPayout = restaurantRate.multiply(BigDecimal.valueOf(totalMonthly));
    BigDecimal estimatedTotalMonthlyPayout = estimatedCourierMonthlyPayout.add(estimatedRestaurantMonthlyPayout);

    Map<String, Object> summary = Map.of(
            "policy_count", policies.size(),
            "restaurant_count", packages.size(),
            "today_packages", totalToday,
            "weekly_packages", totalWeekly,
            "monthly_packages", totalMonthly,
            "courier_rate_amount", courierRate,
            "restaurant_rate_amount", restaurantRate,
            "estimated_courier_monthly_payout", estimatedCourierMonthlyPayout,
            "estimated_restaurant_monthly_payout", estimatedRestaurantMonthlyPayout,
            "estimated_total_monthly_payout", estimatedTotalMonthlyPayout
    );

    return Map.of(
            "companyId", companyId,
            "policies", policies,
            "restaurants", packages,
            "summary", summary
    );
}
}
