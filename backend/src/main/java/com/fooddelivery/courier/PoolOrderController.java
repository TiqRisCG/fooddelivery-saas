package com.fooddelivery.courier;

import com.fooddelivery.order.OrderEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/pool/orders")
public class PoolOrderController {

    private final PoolOrderService poolOrderService;

    public PoolOrderController(PoolOrderService poolOrderService) {
        this.poolOrderService = poolOrderService;
    }

    @GetMapping
    public List<PoolOrderSummary> listPending(@RequestParam UUID companyId) {
        return poolOrderService.listPendingPoolOrders(companyId);
    }

    @PostMapping("/{orderId}/push")
    public OrderEntity pushToPool(@PathVariable UUID orderId) {
        return poolOrderService.sendOrderToPool(orderId);
    }

    @PostMapping("/claim-next")
    public OrderEntity claimNext(
            @RequestParam UUID companyId,
            @RequestParam UUID courierId
    ) {
        return poolOrderService.claimNextPoolOrder(companyId, courierId);
    }
}