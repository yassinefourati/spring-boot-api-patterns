package com.reference.rest.infrastructure.adapter.in.web.mapper;

import com.reference.rest.domain.model.Product;
import com.reference.rest.infrastructure.adapter.in.web.dto.response.ProductResponse;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface ProductWebMapper {

    @Mapping(target = "inStock", expression = "java(product.isInStock())")
    ProductResponse toResponse(Product product);
}
