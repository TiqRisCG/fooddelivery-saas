package com.fooddelivery.billing;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

public interface PlatformFeeEventRepository extends JpaRepository<PlatformFeeEvent, UUID> {
    boolean existsByOrderId(UUID orderId);
}