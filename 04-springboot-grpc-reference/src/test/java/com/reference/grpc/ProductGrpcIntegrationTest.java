package com.reference.grpc;

import com.reference.grpc.client.ProductGrpcClient;
import com.reference.grpc.generated.*;
import com.reference.grpc.infrastructure.security.JwtService;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs the gRPC server in-process and calls it through the real Java client. */
@SpringBootTest(properties = {
    "grpc.server.port=-1",
    "grpc.server.in-process-name=test",
    "grpc.client.product.address=in-process:test"
})
@Testcontainers
class ProductGrpcIntegrationTest {

    @Container @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired ProductGrpcClient client;
    @Autowired JwtService jwt;

    private String admin() { return jwt.issue("admin", List.of(new SimpleGrantedAuthority("ROLE_ADMIN"), new SimpleGrantedAuthority("ROLE_USER"))); }
    private String user()  { return jwt.issue("alice", List.of(new SimpleGrantedAuthority("ROLE_USER"))); }

    private static CreateProductRequest product(String sku, long cents) {
        return CreateProductRequest.newBuilder().setSku(sku).setName("Product " + sku).setPriceCents(cents).setStock(10).setCategory("grpc-test").build();
    }

    private static String sku() { return "SKU-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(); }

    @Test
    void unary_create_and_get() {
        Product created = client.create(admin(), product(sku(), 1999));
        assertThat(client.get(user(), created.getId()).getPriceCents()).isEqualTo(1999);
    }

    @Test
    void missing_token_is_unauthenticated_and_user_cannot_write() {
        assertThatThrownBy(() -> client.get("not-a-jwt", UUID.randomUUID().toString()))
            .isInstanceOf(StatusRuntimeException.class)
            .extracting(e -> ((StatusRuntimeException) e).getStatus().getCode()).isEqualTo(Status.Code.UNAUTHENTICATED);
        assertThatThrownBy(() -> client.create(user(), product(sku(), 100)))
            .extracting(e -> ((StatusRuntimeException) e).getStatus().getCode()).isEqualTo(Status.Code.PERMISSION_DENIED);
    }

    @Test
    void unknown_id_is_not_found_and_bad_id_is_invalid_argument() {
        assertThatThrownBy(() -> client.get(user(), UUID.randomUUID().toString()))
            .extracting(e -> ((StatusRuntimeException) e).getStatus().getCode()).isEqualTo(Status.Code.NOT_FOUND);
        assertThatThrownBy(() -> client.get(user(), "nope"))
            .extracting(e -> ((StatusRuntimeException) e).getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT);
    }

    @Test
    void client_streaming_reports_per_item_errors() throws Exception {
        String dup = sku();
        BulkCreateResponse r = client.bulkCreate(admin(), List.of(product(dup, 100), product(dup, 200), product("bad sku", 300)));
        assertThat(r.getReceived()).isEqualTo(3);
        assertThat(r.getCreated()).isEqualTo(1);
        assertThat(r.getErrorsList()).extracting(BulkError::getCode).containsExactly("ALREADY_EXISTS", "INVALID_ARGUMENT");
    }

    @Test
    void server_streaming_respects_filter_and_limit() {
        client.create(admin(), product(sku(), 100));
        client.create(admin(), product(sku(), 100));
        List<Product> list = client.list(user(), ListProductsRequest.newBuilder().setCategory("grpc-test").setLimit(2).build());
        assertThat(list).hasSize(2).allMatch(p -> p.getCategory().equals("grpc-test"));
    }

    @Test
    void bidirectional_negotiation_accepts_small_changes_only() throws Exception {
        Product p = client.create(admin(), product(sku(), 10_000));
        List<PriceDecision> decisions = client.negotiate(admin(), List.of(
            PriceProposal.newBuilder().setProductId(p.getId()).setProposedPriceCents(11_000).build(),   // +10% → accepted
            PriceProposal.newBuilder().setProductId(p.getId()).setProposedPriceCents(20_000).build())); // +82% → rejected
        assertThat(decisions).extracting(PriceDecision::getAccepted).containsExactly(true, false);
        assertThat(decisions.get(1).getCurrentPriceCents()).isEqualTo(11_000);
    }
}
