package com.reference.fileapi.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.*;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.io.InputStream;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.NoSuchElementException;
import java.util.Optional;

/** AWS S3 and anything S3-compatible (RustFS, MinIO, Ceph, Wasabi, R2…). One adapter, different endpoint. */
public class S3CompatibleStorage implements FileStoragePort {

    private static final Logger log = LoggerFactory.getLogger(S3CompatibleStorage.class);

    private final S3Client s3;
    private final S3Presigner presigner;
    private final String bucket;
    private final String provider;

    public S3CompatibleStorage(StorageProperties.S3 cfg, String provider) {
        this.bucket = cfg.bucket();
        this.provider = provider;
        AwsCredentialsProvider credentials = cfg.accessKey() == null || cfg.accessKey().isBlank()
            ? DefaultCredentialsProvider.create()
            : StaticCredentialsProvider.create(AwsBasicCredentials.create(cfg.accessKey(), cfg.secretKey()));
        S3Configuration s3cfg = S3Configuration.builder().pathStyleAccessEnabled(cfg.pathStyle()).build();

        var client = S3Client.builder().region(Region.of(cfg.region())).credentialsProvider(credentials).serviceConfiguration(s3cfg);
        if (cfg.endpoint() != null && !cfg.endpoint().isBlank()) client.endpointOverride(URI.create(cfg.endpoint()));
        this.s3 = client.build();

        // Presigned URLs must use the host the CLIENT can reach (e.g. localhost:9000 rather than rustfs:9000 inside Docker)
        String presignEndpoint = cfg.publicEndpoint() != null && !cfg.publicEndpoint().isBlank() ? cfg.publicEndpoint() : cfg.endpoint();
        var p = S3Presigner.builder().region(Region.of(cfg.region())).credentialsProvider(credentials).serviceConfiguration(s3cfg);
        if (presignEndpoint != null && !presignEndpoint.isBlank()) p.endpointOverride(URI.create(presignEndpoint));
        this.presigner = p.build();

        if (cfg.createBucket()) ensureBucket();
    }

    private void ensureBucket() {
        try {
            s3.headBucket(b -> b.bucket(bucket));
        } catch (NoSuchBucketException e) {
            s3.createBucket(b -> b.bucket(bucket));
            log.info("Created bucket {}", bucket);
        } catch (S3Exception e) {
            if (e.statusCode() != 404) throw e;
            s3.createBucket(b -> b.bucket(bucket));
            log.info("Created bucket {}", bucket);
        }
    }

    @Override
    public void put(String key, Path source, long size, String contentType) {
        s3.putObject(PutObjectRequest.builder().bucket(bucket).key(key).contentType(contentType).contentLength(size).build(),
            RequestBody.fromFile(source));
    }

    @Override
    public InputStream get(String key) {
        try {
            return s3.getObject(b -> b.bucket(bucket).key(key));
        } catch (NoSuchKeyException e) {
            throw new NoSuchElementException("Object not found in storage: " + key);
        }
    }

    @Override
    public InputStream getRange(String key, long start, long endInclusive) {
        try {
            return s3.getObject(b -> b.bucket(bucket).key(key).range("bytes=" + start + "-" + endInclusive));
        } catch (NoSuchKeyException e) {
            throw new NoSuchElementException("Object not found in storage: " + key);
        }
    }

    @Override
    public Optional<Long> size(String key) {
        try {
            return Optional.of(s3.headObject(b -> b.bucket(bucket).key(key)).contentLength());
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        } catch (S3Exception e) {
            if (e.statusCode() == 404) return Optional.empty();
            throw e;
        }
    }

    @Override
    public void delete(String key) { s3.deleteObject(b -> b.bucket(bucket).key(key)); }

    @Override
    public String provider() { return provider; }

    @Override
    public Optional<URI> presignedGet(String key, Duration ttl, String downloadFilename) {
        return Optional.of(URI.create(presigner.presignGetObject(r -> r.signatureDuration(ttl).getObjectRequest(g -> g
            .bucket(bucket).key(key).responseContentDisposition(ContentDisposition.attachment(downloadFilename))))
            .url().toString()));
    }

    @Override
    public Optional<URI> presignedPut(String key, Duration ttl, String contentType) {
        return Optional.of(URI.create(presigner.presignPutObject(r -> r.signatureDuration(ttl).putObjectRequest(p -> {
            p.bucket(bucket).key(key);
            if (contentType != null) p.contentType(contentType);
        })).url().toString()));
    }

    @Override
    public void ping() { s3.headBucket(b -> b.bucket(bucket)); }
}
