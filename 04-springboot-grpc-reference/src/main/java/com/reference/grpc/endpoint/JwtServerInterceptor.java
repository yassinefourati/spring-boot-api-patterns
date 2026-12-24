package com.reference.grpc.endpoint;

import com.reference.grpc.infrastructure.security.JwtService;
import io.grpc.*;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * Authenticates every gRPC call from the "authorization: Bearer <jwt>" metadata entry.
 * Health checks and server reflection stay open so load balancers and grpcurl can use them.
 */
@Component
@GlobalServerInterceptor
public class JwtServerInterceptor implements ServerInterceptor {

    static final Metadata.Key<String> AUTHORIZATION = Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);
    private static final Set<String> OPEN_SERVICES = Set.of(
        "grpc.health.v1.Health", "grpc.reflection.v1alpha.ServerReflection", "grpc.reflection.v1.ServerReflection");

    private final JwtService jwtService;

    public JwtServerInterceptor(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> call, Metadata headers, ServerCallHandler<Q, R> next) {
        if (OPEN_SERVICES.contains(call.getMethodDescriptor().getServiceName())) {
            return next.startCall(call, headers);
        }
        String header = headers.get(AUTHORIZATION);
        if (header == null || !header.startsWith("Bearer ")) {
            return reject(call, Status.UNAUTHENTICATED.withDescription("Missing bearer token"));
        }
        try {
            Claims claims = jwtService.parse(header.substring(7));
            List<String> roles = jwtService.authorities(claims).stream()
                .map(a -> a.getAuthority().substring("ROLE_".length())).toList();
            Context ctx = Context.current().withValue(GrpcAuth.CALLER, new GrpcAuth.Caller(claims.getSubject(), roles));
            return Contexts.interceptCall(ctx, call, headers, next);
        } catch (JwtException | IllegalArgumentException e) {
            return reject(call, Status.UNAUTHENTICATED.withDescription("Invalid or expired token"));
        }
    }

    private static <Q, R> ServerCall.Listener<Q> reject(ServerCall<Q, R> call, Status status) {
        call.close(status, new Metadata());
        return new ServerCall.Listener<>() {};
    }
}
