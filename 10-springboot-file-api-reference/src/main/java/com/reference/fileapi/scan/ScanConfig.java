package com.reference.fileapi.scan;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
public class ScanConfig {

    @Bean
    VirusScanner virusScanner(@Value("${app.files.virus-scan.enabled:false}") boolean enabled,
                              @Value("${app.files.virus-scan.host:localhost}") String host,
                              @Value("${app.files.virus-scan.port:3310}") int port,
                              @Value("${app.files.virus-scan.timeout:PT30S}") Duration timeout) {
        if (enabled) return new ClamAvScanner(host, port, timeout);
        LoggerFactory.getLogger(ScanConfig.class).warn("Virus scanning is DISABLED (app.files.virus-scan.enabled=false)");
        return file -> VirusScanner.Result.ok();
    }
}
