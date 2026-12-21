package com.reference.graphql.api;

import com.reference.graphql.application.CustomerService;
import com.reference.graphql.application.OrderService;
import com.reference.graphql.application.ProductService;
import com.reference.graphql.domain.Customer;
import com.reference.graphql.domain.Order;
import com.reference.graphql.domain.OrderItem;
import com.reference.graphql.domain.Product;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.stereotype.Controller;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Relationship fields resolved with @BatchMapping, which registers a DataLoader per field.
 * A query for 50 orders with their customers, items and products runs 4 SQL statements
 * instead of 1 + 50 + 50 + N (the N+1 problem).
 */
@Controller
public class RelationsController {

    private final CustomerService customers;
    private final OrderService orders;
    private final ProductService products;

    public RelationsController(CustomerService customers, OrderService orders, ProductService products) {
        this.customers = customers;
        this.orders = orders;
        this.products = products;
    }

    @BatchMapping(typeName = "Order", field = "customer")
    public Map<Order, Customer> customer(List<Order> list) {
        Map<UUID, Customer> byId = customers.getAll(list.stream().map(Order::getCustomerId).collect(Collectors.toSet()))
            .stream().collect(Collectors.toMap(Customer::getId, Function.identity()));
        Map<Order, Customer> result = new LinkedHashMap<>();
        list.forEach(o -> result.put(o, byId.get(o.getCustomerId())));
        return result;
    }

    @BatchMapping(typeName = "Order", field = "items")
    public Map<Order, List<OrderItem>> items(List<Order> list) {
        Map<UUID, List<OrderItem>> byOrder = orders.itemsByOrders(list.stream().map(Order::getId).toList());
        Map<Order, List<OrderItem>> result = new LinkedHashMap<>();
        list.forEach(o -> result.put(o, byOrder.getOrDefault(o.getId(), List.of())));
        return result;
    }

    @BatchMapping(typeName = "Customer", field = "orders")
    public Map<Customer, List<Order>> orders(List<Customer> list) {
        Map<UUID, List<Order>> byCustomer = orders.byCustomers(list.stream().map(Customer::getId).toList());
        Map<Customer, List<Order>> result = new LinkedHashMap<>();
        list.forEach(c -> result.put(c, byCustomer.getOrDefault(c.getId(), List.of())));
        return result;
    }

    @BatchMapping(typeName = "OrderItem", field = "product")
    public Map<OrderItem, Product> product(List<OrderItem> list) {
        Map<UUID, Product> byId = products.getAll(list.stream().map(OrderItem::getProductId).collect(Collectors.toSet()))
            .stream().collect(Collectors.toMap(Product::getId, Function.identity()));
        Map<OrderItem, Product> result = new LinkedHashMap<>();
        list.forEach(i -> result.put(i, byId.get(i.getProductId())));
        return result;
    }
}
