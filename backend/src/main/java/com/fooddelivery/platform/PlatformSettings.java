package com.fooddelivery.platform;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "platform_settings")
public class PlatformSettings {
    @Id
    private Short id = 1;

    @Column(name = "default_fee_per_delivery", nullable = false, precision = 10, scale = 2)
    private BigDecimal defaultFeePerDelivery;

    @Column(length = 3, nullable = false)
    private String currency = "TRY";

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt = OffsetDateTime.now();

    public Short getId() { return id; }
    public void setId(Short id) { this.id = id; }

    public BigDecimal getDefaultFeePerDelivery() { return defaultFeePerDelivery; }
    public void setDefaultFeePerDelivery(BigDecimal defaultFeePerDelivery) { this.defaultFeePerDelivery = defaultFeePerDelivery; }

    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }

    public UUID getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(UUID updatedBy) { this.updatedBy = updatedBy; }

    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}