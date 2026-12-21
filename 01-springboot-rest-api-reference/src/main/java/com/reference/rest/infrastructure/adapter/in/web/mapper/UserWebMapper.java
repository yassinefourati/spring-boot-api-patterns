package com.reference.rest.infrastructure.adapter.in.web.mapper;

import com.reference.rest.domain.model.Role;
import com.reference.rest.domain.model.User;
import com.reference.rest.infrastructure.adapter.in.web.dto.response.UserResponse;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.Set;
import java.util.stream.Collectors;

@Mapper(componentModel = "spring")
public interface UserWebMapper {

    @Mapping(target = "fullName",  expression = "java(user.getFullName())")
    @Mapping(target = "roles",     expression = "java(mapRoles(user.getRoles()))")
    @Mapping(target = "verified",  source = "verified")
    @Mapping(target = "active",    source = "active")
    UserResponse toResponse(User user);

    default Set<String> mapRoles(Set<Role> roles) {
        if (roles == null) return Set.of();
        return roles.stream().map(Role::getName).collect(Collectors.toSet());
    }
}
