package com.fooddelivery.courier;

import java.math.BigDecimal;
import java.util.UUID;

public record CashLedgerEntryResponse(
        UUID id,
        UUID companyId,
        UUID courierId,
        String entryType,
        BigDecimal amount
) {}