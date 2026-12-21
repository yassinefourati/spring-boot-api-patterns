package com.reference.kafka;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class KafkaReferenceApplication {
    public static void main(String[] args) { SpringApplication.run(KafkaReferenceApplication.class, args); }
}
