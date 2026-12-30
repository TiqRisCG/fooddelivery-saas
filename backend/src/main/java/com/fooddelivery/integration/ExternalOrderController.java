package com.fooddelivery.integration;

import com.fooddelivery.billing.PlatformFeeEvent;
import com.fooddelivery.order.OrderEntity;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/integrations/orders")
public class ExternalOrderController {

    private final ExternalOrderService externalOrderService;

    public ExternalOrderController(ExternalOrderService externalOrderService) {
        this.externalOrderService = externalOrderService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrderEntity createExternalOrder(
            @RequestHeader(name = "X-Integration-Key", required = false) String integrationKey,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody ExternalOrderRequest request
    ) {
        return externalOrderService.ingestChromeExtensionOrder(integrationKey, idempotencyKey, request);
    }

    @PostMapping("/{orderId}/deliver")
    public PlatformFeeEvent completeDelivery(
            @PathVariable UUID orderId,
            @RequestParam(required = false) UUID courierId
    ) {
        return externalOrderService.markDeliveredAndSnapshotFee(orderId, courierId);
    }
}