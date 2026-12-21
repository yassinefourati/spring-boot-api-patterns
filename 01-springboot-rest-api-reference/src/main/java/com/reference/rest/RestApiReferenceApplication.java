package com.reference.rest;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.annotation.EnableTransactionManagement;

@SpringBootApplication
@EnableCaching
@EnableAsync
@EnableJpaAuditing
@EnableTransactionManagement
@EnableAspectJAutoProxy
@EnableScheduling
public class RestApiReferenceApplication {

    public static void main(String[] args) {
        SpringApplication.run(RestApiReferenceApplication.class, args);
    }
}
