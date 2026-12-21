package com.reference.grpc;

import net.devh.boot.grpc.server.autoconfigure.GrpcServerSecurityAutoConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

// gRPC calls are authenticated by JwtServerInterceptor, not by the starter's Spring Security integration
@SpringBootApplication(exclude = GrpcServerSecurityAutoConfiguration.class)
public class GrpcReferenceApplication {
    public static void main(String[] args) {
        SpringApplication.run(GrpcReferenceApplication.class, args);
    }
}
