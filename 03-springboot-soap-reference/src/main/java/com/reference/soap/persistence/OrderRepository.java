package com.reference.soap.persistence;

import com.reference.soap.domain.OrderEntity;
import com.reference.soap.domain.OrderState;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.UUID;

public interface OrderRepository extends JpaRepository<OrderEntity, UUID> {
    @Query("SELECT o FROM OrderEntity o WHERE (:customerId IS NULL OR o.customerId = :customerId) AND (:status IS NULL OR o.status = :status)")
    Page<OrderEntity> search(UUID customerId, OrderState status, Pageable pageable);
    boolean existsByCustomerId(UUID customerId);
}
