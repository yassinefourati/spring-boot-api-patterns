package com.reference.soap.persistence;

import com.reference.soap.domain.CustomerEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface CustomerRepository extends JpaRepository<CustomerEntity, UUID> {
    boolean existsByEmailIgnoreCase(String email);
}
