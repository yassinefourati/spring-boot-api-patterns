package com.reference.fileapi.application;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;
import org.springframework.web.ErrorResponseException;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** Input rules: which types are accepted, how names and tags are cleaned, size limits. */
@Component
public class FilePolicy {

    private static final Pattern TAG = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_-]{0,49}$");
    /** Shown inline by the preview endpoint. Never SVG/HTML (script execution). */
    public static final Set<String> PREVIEWABLE = Set.of("image/jpeg", "image/png", "image/gif", "image/webp", "application/pdf", "text/plain");

    private final Set<String> allowedTypes;
    private final int maxTags;
    private final long maxSize;

    public FilePolicy(@Value("${app.files.allowed-content-types}") List<String> allowedTypes,
                      @Value("${app.files.max-tags:20}") int maxTags,
                      @Value("${spring.servlet.multipart.max-file-size:100MB}") DataSize maxSize) {
        this.allowedTypes = allowedTypes.stream().map(String::strip).filter(t -> !t.isEmpty()).collect(java.util.stream.Collectors.toUnmodifiableSet());
        this.maxTags = maxTags;
        this.maxSize = maxSize.toBytes();
    }

    public void requireAllowed(String detectedType) {
        if (!allowedTypes.contains(detectedType))
            throw problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "File type " + detectedType + " is not allowed. Allowed: " + new TreeSet<>(allowedTypes));
    }

    public void requireSize(long size) {
        if (size <= 0) throw new IllegalArgumentException("File is empty");
        if (size > maxSize) throw problem(HttpStatus.CONTENT_TOO_LARGE, "File exceeds the maximum size of " + maxSize + " bytes");
    }

    public long maxSize() { return maxSize; }

    /** Last path segment, NFC-normalised, no control characters, at most 255 chars. */
    public String cleanFilename(String raw) {
        String name = raw == null ? "" : raw;
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        name = Normalizer.normalize(name, Normalizer.Form.NFC).replaceAll("\\p{Cntrl}", "").strip();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) name = "file";
        return name.length() > 255 ? name.substring(0, 255) : name;
    }

    public List<String> cleanTags(List<String> tags) {
        if (tags == null) return List.of();
        List<String> out = tags.stream().filter(Objects::nonNull).map(String::strip).filter(t -> !t.isEmpty()).distinct().toList();
        if (out.size() > maxTags) throw new IllegalArgumentException("At most " + maxTags + " tags are allowed");
        for (String t : out) if (!TAG.matcher(t).matches())
            throw new IllegalArgumentException("Invalid tag '" + t + "' (1-50 chars: letters, digits, '_' or '-')");
        return out;
    }

    public Map<String, String> cleanMetadata(Map<String, String> metadata) {
        if (metadata == null) return Map.of();
        if (metadata.size() > 50) throw new IllegalArgumentException("At most 50 metadata entries are allowed");
        metadata.forEach((k, v) -> {
            if (k == null || k.isBlank() || k.length() > 100) throw new IllegalArgumentException("Metadata keys must be 1-100 characters");
            if (v != null && v.length() > 1000) throw new IllegalArgumentException("Metadata values must be at most 1000 characters");
        });
        return metadata;
    }

    public static ErrorResponseException problem(HttpStatus status, String detail) {
        return new ErrorResponseException(status, ProblemDetail.forStatusAndDetail(status, detail), null);
    }
}
