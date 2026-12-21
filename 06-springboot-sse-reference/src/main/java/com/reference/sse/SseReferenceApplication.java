package com.reference.sse;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;
@SpringBootApplication
@EnableScheduling
public class SseReferenceApplication {
    public static void main(String[] args) { SpringApplication.run(SseReferenceApplication.class, args); }
}
