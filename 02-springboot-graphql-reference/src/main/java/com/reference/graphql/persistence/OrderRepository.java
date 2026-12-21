package com.reference.graphql.persistence;

import com.reference.graphql.domain.Order;
import com.reference.graphql.domain.OrderStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {

    @Query("""
        SELECT o FROM Order o
        WHERE (:status IS NULL OR o.status = :status)
          AND (:customerId IS NULL OR o.customerId = :customerId)
        """)
    Page<Order> search(OrderStatus status, UUID customerId, Pageable pageable);

    List<Order> findByCustomerIdInOrderByCreatedAtDesc(Collection<UUID> customerIds);

    boolean existsByCustomerId(UUID customerId);
}
