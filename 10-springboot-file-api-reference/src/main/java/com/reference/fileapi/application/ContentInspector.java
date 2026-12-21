package com.reference.fileapi.application;

import org.apache.tika.Tika;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Streams uploads to a temp file while hashing, and detects the real type from the bytes (not the client's header). */
@Component
public class ContentInspector {

    public record Spooled(Path path, long size, String sha256) {}

    private final Tika tika = new Tika();

    public Spooled spool(InputStream in) {
        Path tmp = null;
        try {
            tmp = Files.createTempFile("upload-", ".bin");
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            try (DigestInputStream din = new DigestInputStream(in, sha)) {
                Files.copy(din, tmp, StandardCopyOption.REPLACE_EXISTING);
            }
            return new Spooled(tmp, Files.size(tmp), HexFormat.of().formatHex(sha.digest()));
        } catch (IOException e) {
            deleteQuietly(tmp);
            throw new UncheckedIOException("Could not buffer upload", e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public String sha256(InputStream in) {
        try (in) {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) sha.update(buf, 0, n);
            return HexFormat.of().formatHex(sha.digest());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Magic bytes first, filename as a hint (e.g. to tell CSV from plain text). */
    public String detect(Path file, String filename) {
        try (InputStream in = Files.newInputStream(file)) {
            return tika.detect(in, filename);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static void deleteQuietly(Path p) {
        if (p == null) return;
        try { Files.deleteIfExists(p); } catch (IOException ignored) { /* temp dir cleanup will get it */ }
    }
}
