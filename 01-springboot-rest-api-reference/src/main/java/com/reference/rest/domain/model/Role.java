package com.reference.rest.domain.model;

import lombok.Builder;
import lombok.Getter;

import java.io.Serializable;
import java.util.UUID;

@Getter
@Builder(toBuilder = true)
public class Role implements Serializable {
    private final UUID id;
    private final String name;
    private final String description;
}
