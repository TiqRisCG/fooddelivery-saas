package com.fooddelivery.order;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<OrderEntity, UUID> {
    Optional<OrderEntity> findByCompanyIdAndSourcePlatformAndExternalOrderId(
            UUID companyId,
            String sourcePlatform,
            String externalOrderId
    );
}