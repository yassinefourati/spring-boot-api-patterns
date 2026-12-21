package com.reference.graphql.api;

import com.reference.graphql.application.CustomerService;
import com.reference.graphql.application.Inputs.CreateCustomerInput;
import com.reference.graphql.application.Inputs.UpdateCustomerInput;
import com.reference.graphql.application.PageResult;
import com.reference.graphql.domain.Customer;
import jakarta.validation.Valid;
import org.springframework.data.domain.Sort;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.validation.annotation.Validated;

import java.util.UUID;

@Controller
@Validated
@PreAuthorize("hasRole('USER')")
public class CustomerController {

    private final CustomerService customers;

    public CustomerController(CustomerService customers) {
        this.customers = customers;
    }

    @QueryMapping
    public PageResult<Customer> customers(@Argument Integer page, @Argument Integer size, @Argument String search) {
        return PageResult.of(customers.list(search, PageArgs.of(page, size, Sort.by("name"))));
    }

    @QueryMapping
    public Customer customer(@Argument UUID id) { return customers.get(id); }

    @MutationMapping
    public Customer createCustomer(@Argument @Valid CreateCustomerInput input) { return customers.create(input); }

    @MutationMapping
    public Customer updateCustomer(@Argument UUID id, @Argument @Valid UpdateCustomerInput input) { return customers.update(id, input); }

    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    public boolean deleteCustomer(@Argument UUID id) { return customers.delete(id); }
}
