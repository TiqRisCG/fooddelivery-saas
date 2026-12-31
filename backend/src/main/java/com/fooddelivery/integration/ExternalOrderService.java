package com.fooddelivery.integration;

import com.fooddelivery.billing.PlatformFeeEvent;
import com.fooddelivery.billing.PlatformFeeEventRepository;
import com.fooddelivery.order.OrderEntity;
import com.fooddelivery.order.OrderRepository;
import com.fooddelivery.platform.PlatformSettings;
import com.fooddelivery.platform.PlatformSettingsRepository;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

@Service
public class ExternalOrderService {

    private final JdbcTemplate jdbcTemplate;
    private final OrderRepository orderRepository;
    private final PlatformSettingsRepository settingsRepository;
    private final PlatformFeeEventRepository feeEventRepository;
    private final StringRedisTemplate redisTemplate;

    public ExternalOrderService(
            JdbcTemplate jdbcTemplate,
            OrderRepository orderRepository,
            PlatformSettingsRepository settingsRepository,
            PlatformFeeEventRepository feeEventRepository,
            StringRedisTemplate redisTemplate
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.orderRepository = orderRepository;
        this.settingsRepository = settingsRepository;
        this.feeEventRepository = feeEventRepository;
        this.redisTemplate = redisTemplate;
    }

    @Transactional
    public OrderEntity ingestChromeExtensionOrder(
            String rawIntegrationKey,
            String idempotencyKey,
            ExternalOrderRequest req
    ) {
        if (rawIntegrationKey == null || rawIntegrationKey.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Missing X-Integration-Key");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing Idempotency-Key");
        }

        String keyHash = sha256Hex(rawIntegrationKey.trim());
        Map<String, Object> restaurant = jdbcTemplate.queryForList(
                """
                SELECT r.id, r.company_id, r.is_open, r.overflow_mode_enabled, c.status AS company_status, c.extension_enabled
                FROM restaurants r
                JOIN companies c ON c.id = r.company_id
                WHERE r.id = ? AND r.integration_key_hash = ?
                """,
                req.restaurantId(),
                keyHash
        ).stream().findFirst().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.FORBIDDEN, "Invalid integration key for restaurant")
        );

        String companyStatus = (String) restaurant.get("company_status");
        Boolean extensionEnabled = (Boolean) restaurant.get("extension_enabled");
        if (!"ACTIVE".equals(companyStatus) || Boolean.FALSE.equals(extensionEnabled)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Company or extension is not active");
        }

        UUID companyId = (UUID) restaurant.get("company_id");
        String redisKey = "idem:ext_order:" + companyId + ":" + idempotencyKey.trim();

        Boolean firstSeen = redisTemplate.opsForValue().setIfAbsent(redisKey, "LOCKED", Duration.ofHours(24));
        if (Boolean.FALSE.equals(firstSeen)) {
            return orderRepository
                    .findByCompanyIdAndSourcePlatformAndExternalOrderId(
                            companyId,
                            req.sourcePlatform().trim(),
                            req.externalOrderId().trim()
                    )
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Duplicate Idempotency-Key"));
        }

        var existing = orderRepository.findByCompanyIdAndSourcePlatformAndExternalOrderId(
                companyId,
                req.sourcePlatform().trim(),
                req.externalOrderId().trim()
        );
        if (existing.isPresent()) {
            return existing.get();
        }

        boolean overflowEnabled = Boolean.TRUE.equals(restaurant.get("overflow_mode_enabled"));
        boolean routeOverflow = overflowEnabled || Boolean.TRUE.equals(req.routeToOverflowPool());

        OrderEntity order = new OrderEntity();
        order.setCompanyId(companyId);
        order.setRestaurantId(req.restaurantId());
        order.setOrderSource("CHROME_EXTENSION");
        order.setSourcePlatform(req.sourcePlatform().trim());
        order.setExternalOrderId(req.externalOrderId().trim());
        order.setCustomerName(req.customerName());
        order.setCustomerPhone(req.customerPhone());
        order.setFullAddress(req.fullAddress());
        order.setItemsSummary(req.itemsSummary());
        order.setSubtotalAmount(req.subtotalAmount());
        order.setPaymentMethod(req.paymentMethod() == null || req.paymentMethod().isBlank() ? "ONLINE" : req.paymentMethod().trim());
        order.setDeliveryNote(req.deliveryNote());

        if (routeOverflow) {
            order.setFulfillmentSource("POOL_OVERFLOW");
            order.setStatus("POOL_PENDING");
            order.setPooledAt(OffsetDateTime.now());
        } else {
            order.setFulfillmentSource("STORE_LOCKED");
            order.setStatus("NEW");
        }

        OrderEntity saved = orderRepository.save(order);
        redisTemplate.opsForValue().set(redisKey, saved.getId().toString(), Duration.ofHours(24));

        jdbcTemplate.update(
                """
                INSERT INTO audit_logs (company_id, action, entity_type, entity_id, details_json)
                VALUES (?, 'CHROME_ORDER_INGESTED', 'ORDER', ?, cast(? as jsonb))
                """,
                companyId,
                saved.getId(),
                "{\"platform\":\"" + escapeJson(saved.getSourcePlatform()) + "\",\"externalOrderId\":\"" + escapeJson(saved.getExternalOrderId()) + "\",\"fulfillment\":\"" + saved.getFulfillmentSource() + "\"}"
        );

        return saved;
    }

    @Transactional
    public PlatformFeeEvent markDeliveredAndSnapshotFee(UUID orderId, UUID courierId) {
        OrderEntity order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));

    if ("CANCELLED".equals(order.getStatus())) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Cancelled order cannot be delivered");
    }

        if (courierId != null) {
            order.setCourierId(courierId);
        }
        order.setStatus("DELIVERED");
        order.setDeliveredAt(OffsetDateTime.now());
        orderRepository.save(order);

        if (feeEventRepository.existsByOrderId(order.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Fee snapshot already recorded for order");
        }

        BigDecimal customFee = jdbcTemplate.queryForObject(
                "SELECT custom_fee_per_delivery FROM companies WHERE id = ?",
                BigDecimal.class,
                order.getCompanyId()
        );

        BigDecimal unitFee = customFee != null
                ? customFee
                : settingsRepository.findById((short) 1)
                        .map(PlatformSettings::getDefaultFeePerDelivery)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Platform settings missing"));

        PlatformFeeEvent event = new PlatformFeeEvent();
        event.setCompanyId(order.getCompanyId());
        event.setOrderId(order.getId());
        event.setCourierId(order.getCourierId());
        event.setUnitFeeTry(unitFee);
        event.setStatus("BILLABLE");

    try {
        return feeEventRepository.saveAndFlush(event);
    } catch (DataIntegrityViolationException ex) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Fee snapshot already recorded for order");
    }
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String escapeJson(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}