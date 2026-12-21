package com.reference.grpc.endpoint;

import com.google.protobuf.Timestamp;
import com.reference.grpc.domain.ProductEntity;
import com.reference.grpc.generated.Product;

import java.time.OffsetDateTime;

final class ProtoMapper {
    private ProtoMapper() {}

    static Product toProto(ProductEntity e) {
        Product.Builder b = Product.newBuilder()
            .setId(e.getId().toString())
            .setSku(e.getSku())
            .setName(e.getName())
            .setPriceCents(e.priceCents())
            .setStock(e.getStock());
        if (e.getDescription() != null) b.setDescription(e.getDescription());
        if (e.getCategory() != null) b.setCategory(e.getCategory());
        if (e.getCreatedAt() != null) b.setCreatedAt(ts(e.getCreatedAt()));
        if (e.getUpdatedAt() != null) b.setUpdatedAt(ts(e.getUpdatedAt()));
        return b.build();
    }

    private static Timestamp ts(OffsetDateTime t) {
        return Timestamp.newBuilder().setSeconds(t.toEpochSecond()).setNanos(t.getNano()).build();
    }
}
