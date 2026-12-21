package com.reference.rest.application.port.in;

import com.reference.rest.domain.model.User;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.CreateUserRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.UpdateUserRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

public interface UserUseCase {

    User createUser(CreateUserRequest request);

    User getUserById(UUID id);

    User getUserByUsername(String username);

    Page<User> getUsers(Pageable pageable);
    Page<User> searchUsers(String query, Pageable pageable);

    User updateUser(UUID id, UpdateUserRequest request, UUID updatedBy);

    void deleteUser(UUID id);

    void activateUser(UUID id);

    void deactivateUser(UUID id);
}
