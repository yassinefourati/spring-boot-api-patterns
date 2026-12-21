package com.reference.fileapi.storage;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Locale;

/** Picks the storage backend from app.files.storage.provider — no code change to switch. */
@Configuration
@EnableConfigurationProperties(StorageProperties.class)
public class StorageConfig {

    @Bean
    FileStoragePort fileStorage(StorageProperties props) {
        return switch (props.provider().toLowerCase(Locale.ROOT)) {
            case "minio" -> new S3CompatibleStorage(props.s3(), "MINIO");
            case "s3" -> new S3CompatibleStorage(props.s3(), "S3");
            case "azure" -> new AzureBlobStorage(props.azure());
            case "local" -> new LocalFileStorage(props.local());
            default -> throw new IllegalStateException("Unknown app.files.storage.provider: " + props.provider()
                + " (expected minio, s3, azure or local)");
        };
    }
}
