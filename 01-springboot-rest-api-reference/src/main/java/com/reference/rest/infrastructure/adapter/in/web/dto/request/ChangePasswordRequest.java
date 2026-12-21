package com.reference.rest.infrastructure.adapter.in.web.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import lombok.Data;

@Data
@Schema(description = "Request to change the authenticated user's password")
public class ChangePasswordRequest {

    @NotBlank(message = "Current password is required")
    @Schema(example = "OldPass@123")
    private String currentPassword;

    @NotBlank(message = "New password is required")
    @Size(min = 8, max = 128)
    @Pattern(regexp = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[@$!%*?&]).+$",
             message = "Password must contain uppercase, lowercase, digit, and special character")
    @Schema(example = "NewStr0ng@Pass!")
    private String newPassword;

    @NotBlank(message = "Password confirmation is required")
    @Schema(example = "NewStr0ng@Pass!")
    private String confirmPassword;
}
