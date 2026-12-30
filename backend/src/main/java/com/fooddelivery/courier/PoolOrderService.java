package com.fooddelivery.courier;

import com.fooddelivery.order.OrderEntity;
import com.fooddelivery.order.OrderRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Service
public class PoolOrderService {

    private final JdbcTemplate jdbcTemplate;
    private final OrderRepository orderRepository;

    public PoolOrderService(JdbcTemplate jdbcTemplate, OrderRepository orderRepository) {
        this.jdbcTemplate = jdbcTemplate;
        this.orderRepository = orderRepository;
    }

    public List<PoolOrderSummary> listPendingPoolOrders(UUID companyId) {
        return jdbcTemplate.query(
                """
                SELECT id, restaurant_id, source_platform, external_order_id,
                       full_address, subtotal_amount, payment_method, status, pooled_at
                FROM orders
                WHERE company_id = ?
                  AND status = 'POOL_PENDING'
                  AND courier_id IS NULL
                ORDER BY pooled_at ASC NULLS LAST, created_at ASC
                """,
                (rs, rowNum) -> {
                    Timestamp ts = rs.getTimestamp("pooled_at");
                    OffsetDateTime pooledAt = ts == null ? null : ts.toInstant().atOffset(ZoneOffset.UTC);
                    BigDecimal subtotal = rs.getBigDecimal("subtotal_amount");
                    return new PoolOrderSummary(
                            rs.getObject("id", UUID.class),
                            rs.getObject("restaurant_id", UUID.class),
                            rs.getString("source_platform"),
                            rs.getString("external_order_id"),
                            rs.getString("full_address"),
                            subtotal == null ? BigDecimal.ZERO : subtotal,
                            rs.getString("payment_method"),
                            rs.getString("status"),
                            pooledAt
                    );
                },
                companyId
        );
    }

    @Transactional
    public OrderEntity sendOrderToPool(UUID orderId) {
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));

        if ("DELIVERED".equals(order.getStatus()) || "CANCELLED".equals(order.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Order cannot be pooled in status: " + order.getStatus());
        }

        order.setFulfillmentSource("POOL_OVERFLOW");
        order.setStatus("POOL_PENDING");
        order.setPooledAt(OffsetDateTime.now());
        return orderRepository.save(order);
    }

    @Transactional
    public OrderEntity claimNextPoolOrder(UUID companyId, UUID courierId) {
        List<UUID> candidates = jdbcTemplate.queryForList(
                """
                SELECT id
                FROM orders
                WHERE company_id = ?
                  AND status = 'POOL_PENDING'
                  AND courier_id IS NULL
                ORDER BY pooled_at ASC NULLS LAST, created_at ASC
                FOR UPDATE SKIP LOCKED
                LIMIT 1
                """,
                UUID.class,
                companyId
        );

        if (candidates.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No available pool orders");
        }

        UUID orderId = candidates.get(0);
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));

        order.setCourierId(courierId);
        order.setStatus("ASSIGNED_FROM_POOL");
        OrderEntity saved = orderRepository.save(order);

        jdbcTemplate.update(
                """
                INSERT INTO audit_logs (company_id, action, entity_type, entity_id, details_json)
                VALUES (?, 'ORDER_CLAIMED_FROM_POOL', 'ORDER', ?, cast(? as jsonb))
                """,
                companyId,
                saved.getId(),
                "{\"courierId\":\"" + courierId + "\"}"
        );

        return saved;
    }
}