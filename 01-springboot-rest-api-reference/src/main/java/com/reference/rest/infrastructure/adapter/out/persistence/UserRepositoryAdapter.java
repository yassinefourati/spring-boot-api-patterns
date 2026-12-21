package com.reference.rest.infrastructure.adapter.out.persistence;

import com.reference.rest.application.port.out.UserRepository;
import com.reference.rest.domain.exception.BusinessException;
import com.reference.rest.domain.model.Role;
import com.reference.rest.domain.model.User;
import com.reference.rest.infrastructure.adapter.out.persistence.entity.RoleEntity;
import com.reference.rest.infrastructure.adapter.out.persistence.entity.UserEntity;
import com.reference.rest.infrastructure.adapter.out.persistence.mapper.UserPersistenceMapper;
import com.reference.rest.infrastructure.adapter.out.persistence.repository.RoleJpaRepository;
import com.reference.rest.infrastructure.adapter.out.persistence.repository.UserJpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Persistence adapter for users.
 * Roles are resolved to managed RoleEntity rows by name (never inserted from the domain),
 * and updates copy domain fields onto the loaded entity so columns the domain does not
 * model (login_attempts, locked_until, last_login_ip) are preserved.
 */
@Component
public class UserRepositoryAdapter implements UserRepository {

    private final UserJpaRepository jpaRepo;
    private final RoleJpaRepository roleRepo;
    private final UserPersistenceMapper mapper;

    public UserRepositoryAdapter(UserJpaRepository jpaRepo, RoleJpaRepository roleRepo, UserPersistenceMapper mapper) {
        this.jpaRepo = jpaRepo;
        this.roleRepo = roleRepo;
        this.mapper = mapper;
    }

    @Override
    public User save(User user) {
        UserEntity entity = user.getId() == null
            ? new UserEntity()
            : jpaRepo.findById(user.getId()).orElseGet(UserEntity::new);
        entity.setUsername(user.getUsername());
        entity.setEmail(user.getEmail());
        entity.setPasswordHash(user.getPasswordHash());
        entity.setFirstName(user.getFirstName());
        entity.setLastName(user.getLastName());
        entity.setPhone(user.getPhone());
        entity.setActive(user.isActive());
        entity.setVerified(user.isVerified());
        entity.setUpdatedBy(user.getUpdatedBy());
        if (entity.getCreatedBy() == null) entity.setCreatedBy(user.getCreatedBy());
        entity.setRoles(resolveRoles(user.getRoles()));
        return mapper.toDomain(jpaRepo.saveAndFlush(entity));
    }

    private Set<RoleEntity> resolveRoles(Set<Role> roles) {
        if (roles == null || roles.isEmpty()) return new HashSet<>();
        Set<String> names = roles.stream().map(Role::getName).collect(Collectors.toSet());
        Set<RoleEntity> found = roleRepo.findByNameIn(names);
        if (found.size() != names.size()) {
            throw new BusinessException("UNKNOWN_ROLE", "Unknown role(s): " + names);
        }
        return new HashSet<>(found);
    }

    @Override public Optional<User> findById(UUID id)           { return jpaRepo.findById(id).map(mapper::toDomain); }
    @Override public Optional<User> findByUsername(String u)    { return jpaRepo.findByUsername(u).map(mapper::toDomain); }
    @Override public Optional<User> findByEmail(String e)       { return jpaRepo.findByEmail(e).map(mapper::toDomain); }
    @Override public Page<User> findAll(Pageable p)             { return jpaRepo.findAll(p).map(mapper::toDomain); }
    @Override public Page<User> search(String q, Pageable p)    { return jpaRepo.search(q, p).map(mapper::toDomain); }
    @Override public boolean existsByUsername(String u)         { return jpaRepo.existsByUsername(u); }
    @Override public boolean existsByEmail(String e)            { return jpaRepo.existsByEmail(e); }
    @Override public void deleteById(UUID id)                   { jpaRepo.deleteById(id); }
}
