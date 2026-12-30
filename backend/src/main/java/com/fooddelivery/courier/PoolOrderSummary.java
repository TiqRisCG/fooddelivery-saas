package com.fooddelivery.courier;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record PoolOrderSummary(
        UUID id,
        UUID restaurantId,
        String sourcePlatform,
        String externalOrderId,
        String fullAddress,
        BigDecimal subtotalAmount,
        String paymentMethod,
        String status,
        OffsetDateTime pooledAt
) {}