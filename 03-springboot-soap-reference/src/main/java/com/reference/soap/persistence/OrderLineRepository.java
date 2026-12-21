package com.reference.soap.persistence;

import com.reference.soap.domain.OrderLineEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface OrderLineRepository extends JpaRepository<OrderLineEntity, UUID> {
    boolean existsByProductId(UUID productId);
}
