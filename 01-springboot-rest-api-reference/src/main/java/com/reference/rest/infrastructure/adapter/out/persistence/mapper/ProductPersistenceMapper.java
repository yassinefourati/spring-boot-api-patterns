package com.reference.rest.infrastructure.adapter.out.persistence.mapper;

import com.reference.rest.domain.model.Product;
import com.reference.rest.infrastructure.adapter.out.persistence.entity.ProductEntity;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface ProductPersistenceMapper {
    Product toDomain(ProductEntity entity);
    ProductEntity toEntity(Product domain);
}
