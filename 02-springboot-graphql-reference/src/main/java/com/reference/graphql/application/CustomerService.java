package com.reference.graphql.application;

import com.reference.graphql.application.Inputs.CreateCustomerInput;
import com.reference.graphql.application.Inputs.UpdateCustomerInput;
import com.reference.graphql.domain.BusinessRuleException;
import com.reference.graphql.domain.Customer;
import com.reference.graphql.domain.NotFoundException;
import com.reference.graphql.persistence.CustomerRepository;
import com.reference.graphql.persistence.OrderRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Service
@Transactional
public class CustomerService {

    private final CustomerRepository customers;
    private final OrderRepository orders;

    public CustomerService(CustomerRepository customers, OrderRepository orders) {
        this.customers = customers;
        this.orders = orders;
    }

    @Transactional(readOnly = true)
    public Page<Customer> list(String search, Pageable pageable) {
        if (search == null || search.isBlank()) return customers.findAll(pageable);
        return customers.findByNameContainingIgnoreCaseOrEmailContainingIgnoreCase(search, search, pageable);
    }

    @Transactional(readOnly = true)
    public Customer get(UUID id) { return customers.findById(id).orElseThrow(() -> new NotFoundException("Customer", id)); }

    @Transactional(readOnly = true)
    public List<Customer> getAll(Collection<UUID> ids) { return customers.findAllById(ids); }

    public Customer create(CreateCustomerInput in) {
        if (customers.existsByEmailIgnoreCase(in.email())) throw new BusinessRuleException("DUPLICATE", "Email already registered");
        Customer c = new Customer();
        c.setName(in.name());
        c.setEmail(in.email().toLowerCase());
        c.setPhone(in.phone());
        return customers.save(c);
    }

    public Customer update(UUID id, UpdateCustomerInput in) {
        Customer c = get(id);
        if (in.name() != null) c.setName(in.name());
        if (in.phone() != null) c.setPhone(in.phone());
        if (in.email() != null && !in.email().equalsIgnoreCase(c.getEmail())) {
            if (customers.existsByEmailIgnoreCase(in.email())) throw new BusinessRuleException("DUPLICATE", "Email already registered");
            c.setEmail(in.email().toLowerCase());
        }
        return c;
    }

    public boolean delete(UUID id) {
        Customer c = get(id);
        if (orders.existsByCustomerId(id)) {
            throw new BusinessRuleException("HAS_ORDERS", "Customer has orders and cannot be deleted");
        }
        customers.delete(c);
        return true;
    }
}
