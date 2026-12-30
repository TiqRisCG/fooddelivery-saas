package com.fooddelivery.integration;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.UUID;

public record ExternalOrderRequest(
        @NotNull UUID restaurantId,
        @NotBlank String sourcePlatform,
        @NotBlank String externalOrderId,
        String customerName,
        String customerPhone,
        @NotBlank String fullAddress,
        String itemsSummary,
        @NotNull @DecimalMin("0.00") BigDecimal subtotalAmount,
        String paymentMethod,
        String deliveryNote,
        Boolean routeToOverflowPool
) {}