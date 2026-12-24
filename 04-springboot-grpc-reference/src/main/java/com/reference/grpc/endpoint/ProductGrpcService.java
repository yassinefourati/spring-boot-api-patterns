package com.reference.grpc.endpoint;

import com.google.protobuf.Empty;
import com.reference.grpc.application.ProductCatalog;
import com.reference.grpc.domain.ProductEntity;
import com.reference.grpc.generated.*;
import io.grpc.Status;
import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;
import org.springframework.grpc.server.service.GrpcService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;

/** gRPC endpoint for the product catalog, implementing the four call types. */
@GrpcService
public class ProductGrpcService extends ProductServiceGrpc.ProductServiceImplBase {

    private static final Logger log = LoggerFactory.getLogger(ProductGrpcService.class);
    private static final int STREAM_PAGE = 100;
    private static final int MAX_BULK = 1_000;

    private final ProductCatalog catalog;

    public ProductGrpcService(ProductCatalog catalog) {
        this.catalog = catalog;
    }

    // ── Unary ────────────────────────────────────────────────────────────────

    @Override
    public void getProduct(GetProductRequest req, StreamObserver<Product> out) {
        out.onNext(ProtoMapper.toProto(catalog.get(req.getId())));
        out.onCompleted();
    }

    @Override
    public void createProduct(CreateProductRequest req, StreamObserver<Product> out) {
        GrpcAuth.requireRole("ADMIN");
        out.onNext(ProtoMapper.toProto(catalog.create(toNew(req))));
        out.onCompleted();
    }

    @Override
    public void updateProduct(UpdateProductRequest req, StreamObserver<Product> out) {
        GrpcAuth.requireRole("ADMIN");
        ProductEntity updated = catalog.update(req.getId(), new ProductCatalog.Changes(
            req.hasName() ? req.getName().getValue() : null,
            req.hasDescription() ? req.getDescription().getValue() : null,
            req.hasPriceCents() ? req.getPriceCents().getValue() : null,
            req.hasStock() ? req.getStock().getValue() : null,
            req.hasCategory() ? req.getCategory().getValue() : null));
        out.onNext(ProtoMapper.toProto(updated));
        out.onCompleted();
    }

    @Override
    public void deleteProduct(DeleteProductRequest req, StreamObserver<Empty> out) {
        GrpcAuth.requireRole("ADMIN");
        catalog.delete(req.getId());
        out.onNext(Empty.getDefaultInstance());
        out.onCompleted();
    }

    // ── Server streaming ─────────────────────────────────────────────────────

    @Override
    public void listProducts(ListProductsRequest req, StreamObserver<Product> out) {
        ServerCallStreamObserver<Product> server = (ServerCallStreamObserver<Product>) out;
        int limit = req.getLimit() <= 0 ? Integer.MAX_VALUE : req.getLimit();
        int sent = 0;
        int page = 0;
        Page<ProductEntity> chunk;
        do {
            chunk = catalog.page(req.getCategory(), req.getInStockOnly(), page++, STREAM_PAGE);
            for (ProductEntity p : chunk) {
                if (server.isCancelled()) {
                    log.debug("ListProducts cancelled by client after {} items", sent);
                    return;
                }
                out.onNext(ProtoMapper.toProto(p));
                if (++sent >= limit) {
                    out.onCompleted();
                    return;
                }
            }
        } while (chunk.hasNext());
        out.onCompleted();
    }

    // ── Client streaming ─────────────────────────────────────────────────────

    @Override
    public StreamObserver<CreateProductRequest> bulkCreateProducts(StreamObserver<BulkCreateResponse> out) {
        if (!authorized(out, "ADMIN")) return ignoring();
        BulkCreateResponse.Builder summary = BulkCreateResponse.newBuilder();
        return new StreamObserver<>() {
            private int index = 0;

            @Override
            public void onNext(CreateProductRequest req) {
                int i = index++;
                summary.setReceived(i + 1);
                if (i >= MAX_BULK) {
                    summary.addErrors(BulkError.newBuilder().setIndex(i).setCode("RESOURCE_EXHAUSTED")
                        .setMessage("Bulk limit of " + MAX_BULK + " exceeded"));
                    return;
                }
                try {
                    summary.addProducts(ProtoMapper.toProto(catalog.create(toNew(req))));   // one transaction per item
                    summary.setCreated(summary.getCreated() + 1);
                } catch (RuntimeException e) {
                    Status s = GrpcErrors.toStatus(e);
                    summary.addErrors(BulkError.newBuilder().setIndex(i).setCode(s.getCode().name())
                        .setMessage(s.getDescription() == null ? "" : s.getDescription()));
                }
            }

            @Override
            public void onError(Throwable t) {
                log.warn("BulkCreateProducts aborted by client after {} items: {}", index, t.getMessage());
            }

            @Override
            public void onCompleted() {
                out.onNext(summary.build());
                out.onCompleted();
            }
        };
    }

    // ── Bidirectional streaming ──────────────────────────────────────────────

    @Override
    public StreamObserver<PriceProposal> negotiatePrice(StreamObserver<PriceDecision> out) {
        if (!authorized(out, "ADMIN")) return ignoring();
        return new StreamObserver<>() {
            private boolean closed;   // after onError nothing more may be sent on this call

            @Override
            public void onNext(PriceProposal proposal) {
                if (closed) return;
                try {
                    boolean accepted = catalog.proposePrice(proposal.getProductId(), proposal.getProposedPriceCents());
                    long current = catalog.get(proposal.getProductId()).priceCents();
                    out.onNext(PriceDecision.newBuilder()
                        .setProductId(proposal.getProductId())
                        .setAccepted(accepted)
                        .setCurrentPriceCents(current)
                        .setMessage(accepted ? "Price updated" : "Rejected: change exceeds 20% of current price")
                        .build());
                } catch (RuntimeException e) {
                    // A bad proposal ends the stream with a proper status; earlier decisions stay applied.
                    closed = true;
                    out.onError(GrpcErrors.toStatus(e).asRuntimeException());
                }
            }

            @Override
            public void onError(Throwable t) {
                log.debug("NegotiatePrice stream closed by client: {}", t.getMessage());
            }

            @Override
            public void onCompleted() {
                if (!closed) out.onCompleted();
            }
        };
    }

    /** Streaming handlers must report auth failures through the observer, not by throwing. */
    private static boolean authorized(StreamObserver<?> out, String role) {
        try {
            GrpcAuth.requireRole(role);
            return true;
        } catch (RuntimeException e) {
            out.onError(GrpcErrors.toStatus(e).asRuntimeException());
            return false;
        }
    }

    private static <T> StreamObserver<T> ignoring() {
        return new StreamObserver<>() {
            @Override public void onNext(T value) {}
            @Override public void onError(Throwable t) {}
            @Override public void onCompleted() {}
        };
    }

    private static ProductCatalog.NewProduct toNew(CreateProductRequest r) {
        return new ProductCatalog.NewProduct(r.getSku(), r.getName(), r.getDescription(), r.getPriceCents(), r.getStock(), r.getCategory());
    }
}
