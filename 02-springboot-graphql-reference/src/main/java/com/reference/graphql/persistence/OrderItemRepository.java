package com.reference.graphql.persistence;

import com.reference.graphql.domain.OrderItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface OrderItemRepository extends JpaRepository<OrderItem, UUID> {
    List<OrderItem> findByOrderIdIn(Collection<UUID> orderIds);
    List<OrderItem> findByOrderId(UUID orderId);
    boolean existsByProductId(UUID productId);
}
