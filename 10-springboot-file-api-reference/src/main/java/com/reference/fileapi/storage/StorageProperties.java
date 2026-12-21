package com.reference.fileapi.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.files.storage")
public record StorageProperties(String provider, S3 s3, Azure azure, Local local) {
    public record S3(String endpoint, String publicEndpoint, String region, String bucket, String accessKey,
                     String secretKey, boolean pathStyle, boolean createBucket) {}
    public record Azure(String connectionString, String container) {}
    public record Local(String rootDir) {}
}
