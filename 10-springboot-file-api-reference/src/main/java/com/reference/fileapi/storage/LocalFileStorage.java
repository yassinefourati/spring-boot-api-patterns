package com.reference.fileapi.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.NoSuchElementException;
import java.util.Optional;

/** Local disk, for development and single-node deployments. No presigned URLs. */
public class LocalFileStorage implements FileStoragePort {

    private final Path root;

    public LocalFileStorage(StorageProperties.Local cfg) {
        this.root = Path.of(cfg.rootDir()).toAbsolutePath().normalize();
        try {
            Files.createDirectories(root);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create storage directory " + root, e);
        }
    }

    @Override
    public void put(String key, Path source, long size, String contentType) {
        Path target = resolve(key);
        try {
            Files.createDirectories(target.getParent());
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public InputStream get(String key) {
        try {
            return Files.newInputStream(existing(key));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public InputStream getRange(String key, long start, long endInclusive) {
        try {
            FileChannel ch = FileChannel.open(existing(key), StandardOpenOption.READ);
            ch.position(start);
            InputStream in = Channels.newInputStream(ch);
            return new java.io.FilterInputStream(in) {
                long remaining = endInclusive - start + 1;
                @Override public int read() throws IOException {
                    if (remaining <= 0) return -1;
                    int b = super.read();
                    if (b >= 0) remaining--;
                    return b;
                }
                @Override public int read(byte[] buf, int off, int len) throws IOException {
                    if (remaining <= 0) return -1;
                    int n = super.read(buf, off, (int) Math.min(len, remaining));
                    if (n > 0) remaining -= n;
                    return n;
                }
            };
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public Optional<Long> size(String key) {
        Path p = resolve(key);
        try {
            return Files.exists(p) ? Optional.of(Files.size(p)) : Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void delete(String key) {
        try {
            Files.deleteIfExists(resolve(key));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public String provider() { return "LOCAL"; }

    @Override
    public void ping() {
        if (!Files.isWritable(root)) throw new IllegalStateException("Storage directory is not writable: " + root);
    }

    private Path existing(String key) {
        Path p = resolve(key);
        if (!Files.exists(p)) throw new NoSuchElementException("Object not found in storage: " + key);
        return p;
    }

    /** Defence in depth: keys are app-generated, but never allow escaping the root. */
    private Path resolve(String key) {
        Path p = root.resolve(key).normalize();
        if (!p.startsWith(root)) throw new IllegalArgumentException("Invalid storage key");
        return p;
    }
}
