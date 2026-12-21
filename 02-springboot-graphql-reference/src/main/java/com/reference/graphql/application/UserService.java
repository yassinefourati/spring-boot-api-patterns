package com.reference.graphql.application;

import com.reference.graphql.application.Inputs.CreateUserInput;
import com.reference.graphql.application.Inputs.UpdateUserInput;
import com.reference.graphql.domain.BusinessRuleException;
import com.reference.graphql.domain.NotFoundException;
import com.reference.graphql.domain.Role;
import com.reference.graphql.domain.UserAccount;
import com.reference.graphql.persistence.UserAccountRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
@Transactional
public class UserService {

    private final UserAccountRepository users;

    public UserService(UserAccountRepository users) {
        this.users = users;
    }

    @Transactional(readOnly = true)
    public Page<UserAccount> list(Pageable pageable) { return users.findAll(pageable); }

    @Transactional(readOnly = true)
    public UserAccount get(UUID id) { return users.findById(id).orElseThrow(() -> new NotFoundException("User", id)); }

    @Transactional(readOnly = true)
    public Optional<UserAccount> byUsername(String username) { return users.findByUsername(username); }

    public UserAccount create(CreateUserInput in) {
        if (users.existsByUsername(in.username())) throw new BusinessRuleException("DUPLICATE", "Username already taken");
        if (users.existsByEmailIgnoreCase(in.email())) throw new BusinessRuleException("DUPLICATE", "Email already registered");
        UserAccount u = new UserAccount();
        u.setUsername(in.username());
        u.setEmail(in.email().toLowerCase());
        u.setRole(in.role() == null ? Role.USER : in.role());
        return users.save(u);
    }

    public UserAccount update(UUID id, UpdateUserInput in) {
        UserAccount u = get(id);
        if (in.email() != null && !in.email().equalsIgnoreCase(u.getEmail())) {
            if (users.existsByEmailIgnoreCase(in.email())) throw new BusinessRuleException("DUPLICATE", "Email already registered");
            u.setEmail(in.email().toLowerCase());
        }
        if (in.role() != null) u.setRole(in.role());
        return u;
    }

    public boolean delete(UUID id) {
        users.delete(get(id));
        return true;
    }
}
