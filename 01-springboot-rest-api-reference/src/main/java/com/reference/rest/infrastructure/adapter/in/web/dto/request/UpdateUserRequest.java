package com.reference.rest.infrastructure.adapter.in.web.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import lombok.Data;

@Data
@Schema(description = "Request body for updating a user — all fields are optional")
public class UpdateUserRequest {

    @Email(message = "Must be a valid email address")
    @Size(max = 255)
    @Schema(example = "newemail@example.com")
    private String email;

    @Size(max = 100)
    @Schema(example = "Jane")
    private String firstName;

    @Size(max = 100)
    @Schema(example = "Smith")
    private String lastName;

    @Pattern(regexp = "^\\+?[1-9]\\d{1,14}$", message = "Phone must be a valid E.164 number")
    @Schema(example = "+15559876543")
    private String phone;
}
