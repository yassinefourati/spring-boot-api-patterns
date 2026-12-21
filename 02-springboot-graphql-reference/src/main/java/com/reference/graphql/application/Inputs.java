package com.reference.graphql.application;

import com.reference.graphql.domain.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** GraphQL input types with Bean Validation; violations become BAD_REQUEST errors listing each field. */
public final class Inputs {
    private Inputs() {}

    public record CreateUserInput(@NotBlank @Size(min = 3, max = 50) @Pattern(regexp = "^[a-zA-Z0-9_-]+$") String username,
                                  @NotBlank @Email String email, Role role) {}
    public record UpdateUserInput(@Email String email, Role role) {}

    public record CreateCustomerInput(@NotBlank @Size(max = 255) String name, @NotBlank @Email String email,
                                      @Pattern(regexp = "^\\+?[0-9 ()-]{7,20}$") String phone) {}
    public record UpdateCustomerInput(@Size(min = 1, max = 255) String name, @Email String email,
                                      @Pattern(regexp = "^\\+?[0-9 ()-]{7,20}$") String phone) {}

    public record CreateProductInput(@NotBlank @Size(max = 255) String name, @Size(max = 5000) String description,
                                     @NotNull @DecimalMin("0.00") @Digits(integer = 15, fraction = 4) BigDecimal price,
                                     @NotNull @Min(0) Integer stock, @Size(max = 100) String category) {}
    public record UpdateProductInput(@Size(min = 1, max = 255) String name, @Size(max = 5000) String description,
                                     @DecimalMin("0.00") @Digits(integer = 15, fraction = 4) BigDecimal price,
                                     @Min(0) Integer stock, @Size(max = 100) String category) {}

    public record OrderLineInput(@NotNull UUID productId, @NotNull @Min(1) @Max(1000) Integer quantity) {}
    public record CreateOrderInput(@NotNull UUID customerId, @NotEmpty @Size(max = 50) List<@Valid OrderLineInput> items) {}

    public record ProductFilter(String category, @DecimalMin("0.00") BigDecimal minPrice,
                                @DecimalMin("0.00") BigDecimal maxPrice, Boolean inStock, @Size(max = 100) String search) {}
}
