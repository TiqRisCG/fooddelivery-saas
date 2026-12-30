package com.fooddelivery.courier;

import java.math.BigDecimal;
import java.util.UUID;

public record CashLedgerSummary(
        UUID companyId,
        UUID courierId,
        BigDecimal cashOnHand,
        BigDecimal collectedPosTotal
) {}