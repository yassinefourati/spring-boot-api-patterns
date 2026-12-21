package com.reference.grpc.endpoint;

import io.grpc.Context;
import io.grpc.Status;

import java.util.List;

/** Caller identity for the current gRPC call, placed in the io.grpc.Context by the auth interceptor. */
public final class GrpcAuth {

    public record Caller(String username, List<String> roles) {
        public boolean hasRole(String role) { return roles.contains(role); }
    }

    public static final Context.Key<Caller> CALLER = Context.key("caller");

    private GrpcAuth() {}

    public static Caller caller() {
        Caller c = CALLER.get();
        if (c == null) throw Status.UNAUTHENTICATED.withDescription("Missing caller").asRuntimeException();
        return c;
    }

    public static void requireRole(String role) {
        if (!caller().hasRole(role)) {
            throw Status.PERMISSION_DENIED.withDescription("Requires role " + role).asRuntimeException();
        }
    }
}
