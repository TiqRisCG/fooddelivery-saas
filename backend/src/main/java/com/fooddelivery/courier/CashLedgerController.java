package com.fooddelivery.courier;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/cash-ledger")
public class CashLedgerController {

    private final CashLedgerService cashLedgerService;

    public CashLedgerController(CashLedgerService cashLedgerService) {
        this.cashLedgerService = cashLedgerService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CashLedgerEntryResponse addEntry(@Valid @RequestBody CashLedgerRequest request) {
        return cashLedgerService.recordEntry(request);
    }

    @GetMapping("/summary")
    public CashLedgerSummary getSummary(
            @RequestParam UUID companyId,
            @RequestParam UUID courierId
    ) {
        return cashLedgerService.getCourierCashSummary(companyId, courierId);
    }
}