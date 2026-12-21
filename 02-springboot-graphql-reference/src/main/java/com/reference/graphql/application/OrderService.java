package com.reference.graphql.application;

import com.reference.graphql.application.Inputs.CreateOrderInput;
import com.reference.graphql.application.Inputs.OrderLineInput;
import com.reference.graphql.domain.*;
import com.reference.graphql.persistence.CustomerRepository;
import com.reference.graphql.persistence.OrderItemRepository;
import com.reference.graphql.persistence.OrderRepository;
import com.reference.graphql.persistence.ProductRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional
public class OrderService {

    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final ProductRepository products;
    private final CustomerRepository customers;
    private final ApplicationEventPublisher events;

    public OrderService(OrderRepository orders, OrderItemRepository items, ProductRepository products,
                        CustomerRepository customers, ApplicationEventPublisher events) {
        this.orders = orders;
        this.items = items;
        this.products = products;
        this.customers = customers;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public Page<Order> list(OrderStatus status, UUID customerId, Pageable pageable) {
        return orders.search(status, customerId, pageable);
    }

    @Transactional(readOnly = true)
    public Order get(UUID id) { return orders.findById(id).orElseThrow(() -> new NotFoundException("Order", id)); }

    @Transactional(readOnly = true)
    public Map<UUID, List<Order>> byCustomers(Collection<UUID> customerIds) {
        return orders.findByCustomerIdInOrderByCreatedAtDesc(customerIds).stream()
            .collect(Collectors.groupingBy(Order::getCustomerId));
    }

    @Transactional(readOnly = true)
    public Map<UUID, List<OrderItem>> itemsByOrders(Collection<UUID> orderIds) {
        return items.findByOrderIdIn(orderIds).stream().collect(Collectors.groupingBy(OrderItem::getOrderId));
    }

    /** Validates every line, reserves stock (optimistic locking) and stores the order in one transaction. */
    public Order create(CreateOrderInput in) {
        if (!customers.existsById(in.customerId())) throw new NotFoundException("Customer", in.customerId());

        Map<UUID, Integer> qtyByProduct = new LinkedHashMap<>();
        for (OrderLineInput line : in.items()) qtyByProduct.merge(line.productId(), line.quantity(), Integer::sum);

        Map<UUID, Product> found = products.findAllById(qtyByProduct.keySet()).stream()
            .collect(Collectors.toMap(Product::getId, p -> p));
        for (UUID id : qtyByProduct.keySet()) if (!found.containsKey(id)) throw new NotFoundException("Product", id);

        Order order = new Order();
        order.setCustomerId(in.customerId());
        order = orders.save(order);

        BigDecimal total = BigDecimal.ZERO;
        for (var e : qtyByProduct.entrySet()) {
            Product p = found.get(e.getKey());
            p.reserve(e.getValue());
            OrderItem item = new OrderItem();
            item.setOrderId(order.getId());
            item.setProductId(p.getId());
            item.setQuantity(e.getValue());
            item.setUnitPrice(p.getPrice());
            items.save(item);
            total = total.add(item.getSubtotal());
            events.publishEvent(new DomainEvents.ProductStockChanged(p));
        }
        order.setTotalAmount(total);
        events.publishEvent(new DomainEvents.OrderCreated(order));
        return order;
    }

    public Order updateStatus(UUID id, OrderStatus target) {
        if (target == OrderStatus.CANCELLED) return cancel(id);
        Order order = get(id);
        order.moveTo(target);
        events.publishEvent(new DomainEvents.OrderStatusChanged(order));
        return order;
    }

    public Order cancel(UUID id) {
        Order order = get(id);
        order.moveTo(OrderStatus.CANCELLED);
        for (OrderItem item : items.findByOrderId(id)) {
            Product p = products.findById(item.getProductId()).orElseThrow(() -> new NotFoundException("Product", item.getProductId()));
            p.release(item.getQuantity());
            events.publishEvent(new DomainEvents.ProductStockChanged(p));
        }
        events.publishEvent(new DomainEvents.OrderStatusChanged(order));
        return order;
    }

    public boolean delete(UUID id) {
        Order order = get(id);
        if (order.getStatus() != OrderStatus.CANCELLED && order.getStatus() != OrderStatus.DELIVERED) {
            throw new BusinessRuleException("ORDER_ACTIVE", "Only cancelled or delivered orders can be deleted");
        }
        orders.delete(order);   // items removed by ON DELETE CASCADE
        return true;
    }
}
