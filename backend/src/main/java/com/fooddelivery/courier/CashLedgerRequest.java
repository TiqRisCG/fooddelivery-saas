package com.fooddelivery.courier;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.UUID;

public record CashLedgerRequest(
        @NotNull UUID companyId,
        @NotNull UUID courierId,
        UUID orderId,
        @NotBlank String entryType,
        @NotNull @DecimalMin("0.01") BigDecimal amount,
        String note
) {}