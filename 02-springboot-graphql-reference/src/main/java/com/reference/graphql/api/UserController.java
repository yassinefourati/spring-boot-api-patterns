package com.reference.graphql.api;

import com.reference.graphql.application.Inputs.CreateUserInput;
import com.reference.graphql.application.Inputs.UpdateUserInput;
import com.reference.graphql.application.PageResult;
import com.reference.graphql.application.UserService;
import com.reference.graphql.domain.UserAccount;
import jakarta.validation.Valid;
import org.springframework.data.domain.Sort;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.validation.annotation.Validated;

import java.util.UUID;

@Controller
@Validated
public class UserController {

    private final UserService users;

    public UserController(UserService users) {
        this.users = users;
    }

    @QueryMapping
    @PreAuthorize("isAuthenticated()")
    public UserAccount me(Authentication auth) {
        return users.byUsername(auth.getName()).orElse(null);
    }

    @QueryMapping
    @PreAuthorize("hasRole('ADMIN')")
    public PageResult<UserAccount> users(@Argument Integer page, @Argument Integer size) {
        return PageResult.of(users.list(PageArgs.of(page, size, Sort.by("username"))));
    }

    @QueryMapping
    @PreAuthorize("hasRole('ADMIN')")
    public UserAccount user(@Argument UUID id) { return users.get(id); }

    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    public UserAccount createUser(@Argument @Valid CreateUserInput input) { return users.create(input); }

    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    public UserAccount updateUser(@Argument UUID id, @Argument @Valid UpdateUserInput input) { return users.update(id, input); }

    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    public boolean deleteUser(@Argument UUID id) { return users.delete(id); }
}
