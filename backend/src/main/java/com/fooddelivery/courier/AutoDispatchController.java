package com.fooddelivery.courier;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/dispatch")
public class AutoDispatchController {

    private final AutoDispatchService autoDispatchService;

    public AutoDispatchController(AutoDispatchService autoDispatchService) {
        this.autoDispatchService = autoDispatchService;
    }

    @PostMapping("/orders/{orderId}/evaluate")
    public AutoDispatchService.DispatchDecision evaluate(
            @PathVariable UUID orderId,
            @RequestParam(defaultValue = "10") int maxWaitMinutes,
            @RequestParam(defaultValue = "3") int overflowThreshold
    ) {
        return autoDispatchService.routeOrder(orderId, maxWaitMinutes, overflowThreshold);
    }

    @PostMapping("/reclaim-now")
    public Map<String, Object> reclaimNow() {
        int count = autoDispatchService.reclaimPooledOrdersWhenStoreCourierFree();
        return Map.of("reclaimedCount", count, "poolClosedForFreeStoreCouriers", true);
    }
}