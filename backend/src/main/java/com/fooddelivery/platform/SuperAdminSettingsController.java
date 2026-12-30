package com.fooddelivery.platform;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

@RestController
@RequestMapping("/api/super-admin/settings")
@RequiredArgsConstructor
public class SuperAdminSettingsController {

    private final PlatformSettingsRepository repo;

    public record UpdateFeeRequest(
        @NotNull @DecimalMin("0.00") BigDecimal feePerDelivery
    ) {}

    @GetMapping
    public PlatformSettings getSettings() {
        return repo.findById((short) 1)
                .orElseThrow(() -> new IllegalStateException("platform_settings kaydi bulunamadi"));
    }

    @PatchMapping("/fee")
    public PlatformSettings updateFee(@Valid @RequestBody UpdateFeeRequest req) {
        PlatformSettings s = repo.findById((short) 1)
                .orElseThrow(() -> new IllegalStateException("platform_settings kaydi bulunamadi"));
        s.setDefaultFeePerDelivery(req.feePerDelivery());
        s.setUpdatedAt(OffsetDateTime.now());
        return repo.save(s);
    }
}