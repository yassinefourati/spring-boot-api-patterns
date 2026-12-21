package com.reference.graphql.api;

import com.reference.graphql.application.Inputs.CreateProductInput;
import com.reference.graphql.application.Inputs.ProductFilter;
import com.reference.graphql.application.Inputs.UpdateProductInput;
import com.reference.graphql.application.PageResult;
import com.reference.graphql.application.ProductService;
import com.reference.graphql.domain.Product;
import jakarta.validation.Valid;
import org.springframework.data.domain.Sort;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.validation.annotation.Validated;

import java.util.UUID;

/** Product reads are public catalog data; writes need ADMIN. */
@Controller
@Validated
public class ProductController {

    private final ProductService products;

    public ProductController(ProductService products) {
        this.products = products;
    }

    @QueryMapping
    public PageResult<Product> products(@Argument Integer page, @Argument Integer size,
                                        @Argument @Valid ProductFilter filter, @Argument String sort) {
        Sort s = switch (sort == null ? "CREATED_DESC" : sort) {
            case "NAME_ASC" -> Sort.by("name");
            case "PRICE_ASC" -> Sort.by("price");
            case "PRICE_DESC" -> Sort.by(Sort.Direction.DESC, "price");
            default -> Sort.by(Sort.Direction.DESC, "createdAt");
        };
        return PageResult.of(products.list(filter, PageArgs.of(page, size, s)));
    }

    @QueryMapping
    public Product product(@Argument UUID id) { return products.get(id); }

    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    public Product createProduct(@Argument @Valid CreateProductInput input) { return products.create(input); }

    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    public Product updateProduct(@Argument UUID id, @Argument @Valid UpdateProductInput input) { return products.update(id, input); }

    @MutationMapping
    @PreAuthorize("hasRole('ADMIN')")
    public boolean deleteProduct(@Argument UUID id) { return products.delete(id); }
}
