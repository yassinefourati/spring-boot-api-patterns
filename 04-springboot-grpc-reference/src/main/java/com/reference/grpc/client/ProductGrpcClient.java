package com.reference.grpc.client;

import com.reference.grpc.generated.*;
import io.grpc.CallCredentials;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.springframework.grpc.client.GrpcChannelFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

/**
 * Typed Java client for ProductService, showing how to call each RPC type with a bearer token
 * and a deadline. The channel is configured under spring.grpc.client.channel.product.* (target, TLS).
 */
@Component
public class ProductGrpcClient {

    private static final long DEADLINE_SECONDS = 10;

    private final ProductServiceGrpc.ProductServiceBlockingStub blocking;
    private final ProductServiceGrpc.ProductServiceStub async;

    public ProductGrpcClient(GrpcChannelFactory channels) {
        ManagedChannel channel = channels.createChannel("product");   // closed by the factory on shutdown
        this.blocking = ProductServiceGrpc.newBlockingStub(channel);
        this.async = ProductServiceGrpc.newStub(channel);
    }

    public Product get(String token, String id) {
        return blocking.withCallCredentials(bearer(token)).withDeadlineAfter(DEADLINE_SECONDS, TimeUnit.SECONDS)
            .getProduct(GetProductRequest.newBuilder().setId(id).build());
    }

    public Product create(String token, CreateProductRequest request) {
        return blocking.withCallCredentials(bearer(token)).withDeadlineAfter(DEADLINE_SECONDS, TimeUnit.SECONDS)
            .createProduct(request);
    }

    /** Server streaming: iterate lazily as products arrive. */
    public List<Product> list(String token, ListProductsRequest request) {
        Iterator<Product> it = blocking.withCallCredentials(bearer(token)).withDeadlineAfter(DEADLINE_SECONDS, TimeUnit.SECONDS)
            .listProducts(request);
        List<Product> all = new ArrayList<>();
        it.forEachRemaining(all::add);
        return all;
    }

    /** Client streaming: send every request, then wait for the single summary. */
    public BulkCreateResponse bulkCreate(String token, List<CreateProductRequest> requests) throws Exception {
        CompletableFuture<BulkCreateResponse> result = new CompletableFuture<>();
        StreamObserver<CreateProductRequest> sender = async.withCallCredentials(bearer(token))
            .withDeadlineAfter(DEADLINE_SECONDS, TimeUnit.SECONDS)
            .bulkCreateProducts(collector(result));
        requests.forEach(sender::onNext);
        sender.onCompleted();
        return result.get(DEADLINE_SECONDS, TimeUnit.SECONDS);
    }

    /** Bidirectional: send proposals and collect one decision per proposal. */
    public List<PriceDecision> negotiate(String token, List<PriceProposal> proposals) throws Exception {
        List<PriceDecision> decisions = new ArrayList<>();
        CompletableFuture<Void> done = new CompletableFuture<>();
        StreamObserver<PriceProposal> sender = async.withCallCredentials(bearer(token))
            .withDeadlineAfter(DEADLINE_SECONDS, TimeUnit.SECONDS)
            .negotiatePrice(new StreamObserver<>() {
                @Override public void onNext(PriceDecision d) { synchronized (decisions) { decisions.add(d); } }
                @Override public void onError(Throwable t) { done.completeExceptionally(t); }
                @Override public void onCompleted() { done.complete(null); }
            });
        proposals.forEach(sender::onNext);
        sender.onCompleted();
        done.get(DEADLINE_SECONDS, TimeUnit.SECONDS);
        return decisions;
    }

    private static <T> StreamObserver<T> collector(CompletableFuture<T> future) {
        return new StreamObserver<>() {
            private T value;
            @Override public void onNext(T v) { value = v; }
            @Override public void onError(Throwable t) { future.completeExceptionally(t); }
            @Override public void onCompleted() { future.complete(value); }
        };
    }

    static CallCredentials bearer(String token) {
        return new CallCredentials() {
            @Override
            public void applyRequestMetadata(RequestInfo info, Executor executor, MetadataApplier applier) {
                executor.execute(() -> {
                    try {
                        Metadata headers = new Metadata();
                        headers.put(Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER), "Bearer " + token);
                        applier.apply(headers);
                    } catch (RuntimeException e) {
                        applier.fail(Status.UNAUTHENTICATED.withCause(e));
                    }
                });
            }
        };
    }
}
