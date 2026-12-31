package com.fooddelivery.dispatch;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/dispatch/offers")
public class DispatchOfferController {

private static final int OFFER_SECONDS = 10;

private final JdbcTemplate jdbcTemplate;

public DispatchOfferController(JdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
}

@PostMapping("/start")
@Transactional
public Map<String, Object> startOffer(@RequestParam UUID orderId) {
    Map<String, Object> order;
    try {
        order = jdbcTemplate.queryForMap(
                "SELECT id, company_id, restaurant_id, status FROM orders WHERE id = ?",
                orderId
        );
    } catch (EmptyResultDataAccessException ex) {
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found");
    }
    String orderStatus = String.valueOf(order.get("status"));
    if ("CANCELLED".equals(orderStatus) || "DELIVERED".equals(orderStatus)) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Completed or cancelled order cannot start dispatch offer");
    }
    UUID companyId = UUID.fromString(String.valueOf(order.get("company_id")));
    UUID restaurantId = UUID.fromString(String.valueOf(order.get("restaurant_id")));

    jdbcTemplate.update(
            """
            INSERT INTO dispatch_offers (order_id, company_id, restaurant_id, attempt, status, updated_at)
            VALUES (?, ?, ?, 0, 'PENDING', NOW())
            ON CONFLICT (order_id) DO NOTHING
            """,
            orderId, companyId, restaurantId
    );

    return advanceOffer(orderId, false);
}

@PostMapping("/accept")
@Transactional
public Map<String, Object> acceptOffer(@RequestParam UUID orderId, @RequestParam UUID courierId) {
    Map<String, Object> offer = jdbcTemplate.queryForMap(
            "SELECT current_courier_id, expires_at, status FROM dispatch_offers WHERE order_id = ?",
            orderId
    );
    UUID currentCourier = offer.get("current_courier_id") != null
            ? UUID.fromString(String.valueOf(offer.get("current_courier_id")))
            : null;
    Timestamp expiresAt = (Timestamp) offer.get("expires_at");

    if (!courierId.equals(currentCourier) || !"OFFERED".equals(offer.get("status"))) {
        return Map.of("accepted", false, "reason", "OFFER_NOT_ACTIVE");
    }
    if (expiresAt != null && expiresAt.toInstant().isBefore(Instant.now())) {
        return advanceOffer(orderId, true);
    }

    assignOrder(orderId, courierId, "ACCEPTED");
    return Map.of("accepted", true, "orderId", orderId, "courierId", courierId);
}

@PostMapping("/reject")
@Transactional
public Map<String, Object> rejectOffer(@RequestParam UUID orderId, @RequestParam UUID courierId) {
    Map<String, Object> offer = jdbcTemplate.queryForMap(
            "SELECT current_courier_id, rejected_courier_ids FROM dispatch_offers WHERE order_id = ?",
            orderId
    );
    String existing = Objects.toString(offer.get("rejected_courier_ids"), "");
    Set<String> rejected = new LinkedHashSet<>();
    for (String part : existing.split(",")) {
        if (!part.isBlank()) rejected.add(part.trim());
    }
    rejected.add(courierId.toString());

    jdbcTemplate.update(
            "UPDATE dispatch_offers SET rejected_courier_ids = ?, updated_at = NOW() WHERE order_id = ?",
            String.join(",", rejected), orderId
    );

    return advanceOffer(orderId, true);
}

@PostMapping("/tick")
@Transactional
@Scheduled(fixedDelay = 2000)
public Map<String, Object> tickExpiredOffers() {
    List<UUID> expiredOrders = jdbcTemplate.query(
            """
            SELECT order_id
            FROM dispatch_offers
            WHERE status = 'OFFERED'
              AND expires_at IS NOT NULL
              AND expires_at <= NOW()
            """,
            (rs, rowNum) -> UUID.fromString(rs.getString("order_id"))
    );

    int processed = 0;
    for (UUID orderId : expiredOrders) {
        advanceOffer(orderId, true);
        processed++;
    }
    return Map.of("processed", processed);
}

private Map<String, Object> advanceOffer(UUID orderId, boolean incrementAttempt) {
    Map<String, Object> offer = jdbcTemplate.queryForMap(
            "SELECT company_id, restaurant_id, attempt, rejected_courier_ids, status FROM dispatch_offers WHERE order_id = ?",
            orderId
    );
    if ("ACCEPTED".equals(offer.get("status")) || "FORCED_ASSIGNED".equals(offer.get("status"))) {
        return Map.of("orderId", orderId, "status", offer.get("status"));
    }

    UUID companyId = UUID.fromString(String.valueOf(offer.get("company_id")));
    int attempt = ((Number) offer.get("attempt")).intValue() + (incrementAttempt ? 1 : 0);
    String rejectedRaw = Objects.toString(offer.get("rejected_courier_ids"), "");
    List<String> rejectedList = Arrays.stream(rejectedRaw.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .toList();

    List<UUID> candidates = findCandidates(companyId, rejectedList);
    if (candidates.isEmpty()) {
        return Map.of("orderId", orderId, "status", "NO_CANDIDATE", "attempt", attempt);
    }

    // 3. denemede (attempt >= 2) onay/red beklemeden zorunlu atama
    if (attempt >= 2 || candidates.size() == 1) {
        UUID forcedCourier = candidates.get(Math.min(candidates.size() - 1, 0));
        assignOrder(orderId, forcedCourier, "FORCED_ASSIGNED");
        return Map.of(
                "orderId", orderId,
                "status", "FORCED_ASSIGNED",
                "attempt", attempt,
                "assignedCourierId", forcedCourier
        );
    }

    UUID targetCourier = candidates.get(0);
    Instant expiresAt = Instant.now().plusSeconds(OFFER_SECONDS);
    jdbcTemplate.update(
            """
            UPDATE dispatch_offers
            SET current_courier_id = ?,
                attempt = ?,
                expires_at = ?,
                status = 'OFFERED',
                updated_at = NOW()
            WHERE order_id = ?
            """,
            targetCourier, attempt, Timestamp.from(expiresAt), orderId
    );

    return Map.of(
            "orderId", orderId,
            "status", "OFFERED",
            "attempt", attempt,
            "offeredCourierId", targetCourier,
            "expiresInSeconds", OFFER_SECONDS
    );
}

private List<UUID> findCandidates(UUID companyId, List<String> rejectedIds) {
    StringBuilder sql = new StringBuilder(
            """
            SELECT c.id
            FROM couriers c
            WHERE c.company_id = ?
              AND c.availability = 'AVAILABLE'
              AND c.assignment_mode IN ('LOCKED_TO_STORE', 'HYBRID')
              AND NOT EXISTS (
                  SELECT 1 FROM orders o
                  WHERE o.courier_id = c.id
                    AND o.status IN ('ASSIGNED_FROM_POOL', 'PICKED_UP')
              )
            """
    );
    List<Object> params = new ArrayList<>();
    params.add(companyId);

    if (!rejectedIds.isEmpty()) {
        String placeholders = String.join(",", Collections.nCopies(rejectedIds.size(), "?"));
        sql.append(" AND c.id::text NOT IN (").append(placeholders).append(")");
        params.addAll(rejectedIds);
    }

    sql.append(" ORDER BY c.last_seen_at DESC NULLS LAST, c.created_at ASC LIMIT 3");
    return jdbcTemplate.query(
            sql.toString(),
            (rs, rowNum) -> UUID.fromString(rs.getString("id")),
            params.toArray()
    );
}

private void assignOrder(UUID orderId, UUID courierId, String offerStatus) {
    jdbcTemplate.update(
            """
            UPDATE orders
            SET status = 'ASSIGNED_FROM_POOL',
                courier_id = ?,
                pooled_at = NULL
            WHERE id = ?
            """,
            courierId, orderId
    );
    jdbcTemplate.update(
            """
            UPDATE dispatch_offers
            SET current_courier_id = ?,
                expires_at = NULL,
                status = ?,
                updated_at = NOW()
            WHERE order_id = ?
            """,
            courierId, offerStatus, orderId
    );
}
}