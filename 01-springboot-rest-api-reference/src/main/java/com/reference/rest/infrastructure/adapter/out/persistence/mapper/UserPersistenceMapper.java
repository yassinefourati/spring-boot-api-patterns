package com.reference.rest.infrastructure.adapter.out.persistence.mapper;

import com.reference.rest.domain.model.Role;
import com.reference.rest.domain.model.User;
import com.reference.rest.infrastructure.adapter.out.persistence.entity.RoleEntity;
import com.reference.rest.infrastructure.adapter.out.persistence.entity.UserEntity;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.Set;
import java.util.stream.Collectors;

@Mapper(componentModel = "spring")
public interface UserPersistenceMapper {

    @Mapping(source = "active", target = "active")
    @Mapping(source = "verified", target = "verified")
    User toDomain(UserEntity entity);

    @Mapping(source = "active", target = "active")
    @Mapping(source = "verified", target = "verified")
    UserEntity toEntity(User domain);

    default Role toDomainRole(RoleEntity entity) {
        if (entity == null) return null;
        return Role.builder()
                .id(entity.getId())
                .name(entity.getName())
                .description(entity.getDescription())
                .build();
    }

    default Set<Role> toDomainRoles(Set<RoleEntity> entities) {
        if (entities == null) return Set.of();
        return entities.stream().map(this::toDomainRole).collect(Collectors.toSet());
    }
}
