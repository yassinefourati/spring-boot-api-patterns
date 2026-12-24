package com.reference.grpc;

import org.springframework.boot.grpc.server.autoconfigure.security.GrpcServerSecurityAutoConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

// gRPC calls are authenticated by JwtServerInterceptor, not by the starter's Spring Security integration
@SpringBootApplication(exclude = GrpcServerSecurityAutoConfiguration.class)
public class GrpcReferenceApplication {
    public static void main(String[] args) {
        SpringApplication.run(GrpcReferenceApplication.class, args);
    }
}
