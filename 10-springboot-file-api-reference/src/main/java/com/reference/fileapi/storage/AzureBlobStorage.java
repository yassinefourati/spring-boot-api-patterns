package com.reference.fileapi.storage;

import com.azure.storage.blob.BlobClient;
import com.azure.storage.blob.BlobContainerClient;
import com.azure.storage.blob.BlobServiceClientBuilder;
import com.azure.storage.blob.models.BlobHttpHeaders;
import com.azure.storage.blob.models.BlobRange;
import com.azure.storage.blob.models.BlobStorageException;
import com.azure.storage.blob.options.BlobParallelUploadOptions;
import com.azure.storage.blob.sas.BlobSasPermission;
import com.azure.storage.blob.sas.BlobServiceSasSignatureValues;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.NoSuchElementException;
import java.util.Optional;

/** Azure Blob Storage. Presigned links are service SAS tokens (needs an account-key connection string). */
public class AzureBlobStorage implements FileStoragePort {

    private final BlobContainerClient container;

    public AzureBlobStorage(StorageProperties.Azure cfg) {
        if (cfg.connectionString() == null || cfg.connectionString().isBlank())
            throw new IllegalStateException("app.files.storage.azure.connection-string is required for provider=azure");
        this.container = new BlobServiceClientBuilder().connectionString(cfg.connectionString()).buildClient()
            .getBlobContainerClient(cfg.container());
        if (!container.exists()) container.create();
    }

    @Override
    public void put(String key, Path source, long size, String contentType) {
        try (InputStream in = Files.newInputStream(source)) {
            container.getBlobClient(key).uploadWithResponse(new BlobParallelUploadOptions(in)
                .setHeaders(new BlobHttpHeaders().setContentType(contentType)), null, null);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public InputStream get(String key) {
        BlobClient blob = existing(key);
        return blob.openInputStream();
    }

    @Override
    public InputStream getRange(String key, long start, long endInclusive) {
        return existing(key).openInputStream(new BlobRange(start, endInclusive - start + 1), null);
    }

    @Override
    public Optional<Long> size(String key) {
        try {
            return Optional.of(container.getBlobClient(key).getProperties().getBlobSize());
        } catch (BlobStorageException e) {
            if (e.getStatusCode() == 404) return Optional.empty();
            throw e;
        }
    }

    @Override
    public void delete(String key) { container.getBlobClient(key).deleteIfExists(); }

    @Override
    public String provider() { return "AZURE"; }

    @Override
    public Optional<URI> presignedGet(String key, Duration ttl, String downloadFilename) {
        BlobServiceSasSignatureValues sas = new BlobServiceSasSignatureValues(OffsetDateTime.now().plus(ttl),
            new BlobSasPermission().setReadPermission(true)).setContentDisposition(ContentDisposition.attachment(downloadFilename));
        BlobClient blob = container.getBlobClient(key);
        return Optional.of(URI.create(blob.getBlobUrl() + "?" + blob.generateSas(sas)));
    }

    @Override
    public Optional<URI> presignedPut(String key, Duration ttl, String contentType) {
        BlobServiceSasSignatureValues sas = new BlobServiceSasSignatureValues(OffsetDateTime.now().plus(ttl),
            new BlobSasPermission().setCreatePermission(true).setWritePermission(true));
        BlobClient blob = container.getBlobClient(key);
        // Azure clients must also send header x-ms-blob-type: BlockBlob
        return Optional.of(URI.create(blob.getBlobUrl() + "?" + blob.generateSas(sas)));
    }

    @Override
    public void ping() { container.exists(); }

    private BlobClient existing(String key) {
        BlobClient blob = container.getBlobClient(key);
        if (!blob.exists()) throw new NoSuchElementException("Object not found in storage: " + key);
        return blob;
    }
}
