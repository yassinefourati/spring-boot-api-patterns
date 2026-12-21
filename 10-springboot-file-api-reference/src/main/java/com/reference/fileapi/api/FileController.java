package com.reference.fileapi.api;

import com.reference.fileapi.application.FilePolicy;
import com.reference.fileapi.application.FileService;
import com.reference.fileapi.application.FileService.Actor;
import com.reference.fileapi.application.FileService.FileView;
import com.reference.fileapi.domain.AccessLogEntry;
import com.reference.fileapi.domain.FileRecord;
import com.reference.fileapi.storage.ContentDisposition;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.data.domain.Page;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.io.InputStream;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/files")
@Validated
@Tag(name = "Files", description = "Upload, download, preview, versions, integrity, presigned links")
public class FileController {

    public record UpdateRequest(@Size(min = 1, max = 255) String filename, List<String> tags, Map<String, String> metadata) {}

    public record DirectUploadRequest(@NotBlank @Size(max = 255) String filename, @Size(max = 255) String contentType,
                                      @Positive long size, List<String> tags, UUID parentId,
                                      @Min(1) @Max(60) Integer ttlMinutes) {}

    private final FileService files;

    public FileController(FileService files) { this.files = files; }

    // ── Upload ───────────────────────────────────────────────────────────

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Upload (multipart 'file', optional repeated 'tags'). 201 + Location. 415 type not allowed, 413 too large, 422 malware")
    public ResponseEntity<Map<String, Object>> upload(@RequestPart("file") MultipartFile file,
                                                      @RequestParam(required = false) List<String> tags,
                                                      Authentication auth, HttpServletRequest req) {
        FileView v = files.upload(file, tags, actor(auth, req));
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(v.root().getId()).toUri();
        return ResponseEntity.created(location).body(view(v));
    }

    @PostMapping(path = "/{id}/versions", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Upload a new version; the file id stays the same")
    public ResponseEntity<Map<String, Object>> newVersion(@PathVariable UUID id, @RequestPart("file") MultipartFile file,
                                                          Authentication auth, HttpServletRequest req) {
        FileView v = files.uploadVersion(id, file, actor(auth, req));
        return ResponseEntity.status(HttpStatus.CREATED).body(view(v));
    }

    @PostMapping("/uploads")
    @Operation(summary = "Large files: get a presigned PUT URL, upload straight to storage, then call /uploads/{uploadId}/complete")
    public ResponseEntity<FileService.DirectUpload> initiateDirectUpload(@Valid @RequestBody DirectUploadRequest r,
                                                                         Authentication auth, HttpServletRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(files.initiateDirectUpload(r.filename(), r.contentType(), r.size(),
            r.tags(), r.parentId(), r.ttlMinutes() == null ? null : Duration.ofMinutes(r.ttlMinutes()), actor(auth, req)));
    }

    @PostMapping("/uploads/{uploadId}/complete")
    @Operation(summary = "Validate, scan and register a directly uploaded object (same checks as multipart)")
    public ResponseEntity<Map<String, Object>> completeDirectUpload(@PathVariable UUID uploadId, Authentication auth, HttpServletRequest req) {
        FileView v = files.completeDirectUpload(uploadId, actor(auth, req));
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentContextPath().path("/api/files/{id}")
            .buildAndExpand(v.root().getId()).toUri()).body(view(v));
    }

    // ── Read ─────────────────────────────────────────────────────────────

    @GetMapping
    @Operation(summary = "My files (ADMIN: everyone's, or ?owner=). Filters: q (name contains), tag")
    public Page<Map<String, Object>> list(@RequestParam(required = false) String owner, @RequestParam(required = false) String q,
                                          @RequestParam(required = false) String tag,
                                          @RequestParam(defaultValue = "0") @Min(0) int page,
                                          @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
                                          Authentication auth, HttpServletRequest req) {
        return files.search(owner, q, tag, page, size, actor(auth, req)).map(FileController::view);
    }

    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> get(@PathVariable UUID id, @RequestParam(required = false) Integer version,
                                                   Authentication auth, HttpServletRequest req) {
        FileView v = files.view(id, version, actor(auth, req));
        return ResponseEntity.ok().eTag(etag(v.current())).body(view(v));
    }

    @GetMapping("/{id}/versions")
    public List<Map<String, Object>> versions(@PathVariable UUID id, Authentication auth, HttpServletRequest req) {
        return files.versions(id, actor(auth, req)).stream().map(FileController::versionView).toList();
    }

    @GetMapping("/{id}/content")
    @Operation(summary = "Download (attachment). Supports ETag/If-None-Match (304) and single byte ranges (206/416)")
    public ResponseEntity<StreamingResponseBody> download(@PathVariable UUID id, @RequestParam(required = false) Integer version,
                                                          @RequestHeader(value = HttpHeaders.RANGE, required = false) String range,
                                                          @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch,
                                                          Authentication auth, HttpServletRequest req) {
        Actor actor = actor(auth, req);
        FileRecord f = files.view(id, version, actor).current();
        String etag = etag(f);
        if (ifNoneMatch != null && (ifNoneMatch.equals(etag) || ifNoneMatch.equals("*")))
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag).build();

        HttpHeaders h = baseHeaders(f, etag);
        h.set(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment(f.getOriginalFilename()));
        h.set(HttpHeaders.ACCEPT_RANGES, "bytes");

        long size = f.getSizeBytes();
        if (range != null) {
            long[] r = parseRange(range, size);
            if (r == null) {
                h.set(HttpHeaders.CONTENT_RANGE, "bytes */" + size);
                return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE).headers(h).build();
            }
            if (r.length == 2) {
                h.set(HttpHeaders.CONTENT_RANGE, "bytes " + r[0] + "-" + r[1] + "/" + size);
                h.setContentLength(r[1] - r[0] + 1);
                files.logAccess(f, "DOWNLOAD_RANGE", actor);
                return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT).headers(h).body(stream(() -> files.openRange(f, r[0], r[1])));
            }
        }
        h.setContentLength(size);
        files.logAccess(f, "DOWNLOAD", actor);
        return ResponseEntity.ok().headers(h).body(stream(() -> files.open(f)));
    }

    @GetMapping("/{id}/preview")
    @Operation(summary = "Inline view for images, PDF and plain text only (415 otherwise); sandboxed with CSP")
    public ResponseEntity<StreamingResponseBody> preview(@PathVariable UUID id, @RequestParam(required = false) Integer version,
                                                         Authentication auth, HttpServletRequest req) {
        Actor actor = actor(auth, req);
        FileRecord f = files.view(id, version, actor).current();
        if (!FilePolicy.PREVIEWABLE.contains(f.getContentType()))
            throw FilePolicy.problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, f.getContentType() + " cannot be previewed; use /content");
        HttpHeaders h = baseHeaders(f, etag(f));
        h.set(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline(f.getOriginalFilename()));
        h.set("Content-Security-Policy", "sandbox; default-src 'none'; img-src 'self'; style-src 'unsafe-inline'");
        h.setCacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePrivate());
        h.setContentLength(f.getSizeBytes());
        files.logAccess(f, "PREVIEW", actor);
        return ResponseEntity.ok().headers(h).body(stream(() -> files.open(f)));
    }

    @GetMapping("/{id}/thumbnail")
    @Operation(summary = "300×300 JPEG for JPEG/PNG/GIF uploads; 404 when the file has none")
    public ResponseEntity<StreamingResponseBody> thumbnail(@PathVariable UUID id, @RequestParam(required = false) Integer version,
                                                           Authentication auth, HttpServletRequest req) {
        FileRecord f = files.view(id, version, actor(auth, req)).current();
        if (f.getThumbnailPath() == null) throw new NoSuchElementException("No thumbnail for this file");
        return ResponseEntity.ok()
            .contentType(MediaType.IMAGE_JPEG)
            .cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePrivate())
            .eTag("\"thumb-" + f.getChecksumSha256() + "\"")
            .header("X-Content-Type-Options", "nosniff")
            .body(stream(() -> files.openThumbnail(f)));
    }

    @GetMapping("/{id}/verify")
    @Operation(summary = "Re-hash the stored bytes; compare with the checksum recorded at upload and optionally ?sha256=")
    public Map<String, Object> verify(@PathVariable UUID id, @RequestParam(required = false) Integer version,
                                      @RequestParam(required = false) @Pattern(regexp = "(?i)[0-9a-f]{64}") String sha256,
                                      Authentication auth, HttpServletRequest req) {
        return files.verify(id, version, sha256, actor(auth, req));
    }

    @GetMapping("/{id}/download-url")
    @Operation(summary = "Presigned GET URL straight to storage (max 60 min). 501 for providers without presigning (local)")
    public Map<String, Object> downloadUrl(@PathVariable UUID id, @RequestParam(required = false) Integer version,
                                           @RequestParam(defaultValue = "15") @Min(1) @Max(60) int ttlMinutes,
                                           Authentication auth, HttpServletRequest req) {
        URI url = files.presignedDownload(id, version, Duration.ofMinutes(ttlMinutes), actor(auth, req));
        return Map.of("url", url, "expiresAt", Instant.now().plus(Duration.ofMinutes(ttlMinutes)));
    }

    @GetMapping("/{id}/access-log")
    public Page<Map<String, Object>> accessLog(@PathVariable UUID id,
                                               @RequestParam(defaultValue = "0") @Min(0) int page,
                                               @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size,
                                               Authentication auth, HttpServletRequest req) {
        return files.accessLog(id, page, size, actor(auth, req)).map(FileController::logView);
    }

    // ── Write ────────────────────────────────────────────────────────────

    @PatchMapping("/{id}")
    @Operation(summary = "Rename, retag or replace metadata (file-level, applies to all versions)")
    public Map<String, Object> update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest r, Authentication auth, HttpServletRequest req) {
        return view(files.updateAttributes(id, r.filename(), r.tags(), r.metadata(), actor(auth, req)));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete the file, all versions and thumbnails (owner or ADMIN)")
    public ResponseEntity<Void> delete(@PathVariable UUID id, Authentication auth, HttpServletRequest req) {
        files.delete(id, actor(auth, req));
        return ResponseEntity.noContent().build();
    }

    // ── Helpers ──────────────────────────────────────────────────────────

    static Actor actor(Authentication auth, HttpServletRequest req) {
        boolean admin = auth.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        return new Actor(auth.getName(), admin, req.getRemoteAddr(), req.getHeader(HttpHeaders.USER_AGENT));
    }

    private static String etag(FileRecord f) { return "\"" + f.getChecksumSha256() + "\""; }

    private static HttpHeaders baseHeaders(FileRecord f, String etag) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.parseMediaType(f.getContentType()));
        h.setETag(etag);
        h.set("X-Content-Type-Options", "nosniff");
        h.setCacheControl(CacheControl.noCache().cachePrivate());
        return h;
    }

    private interface Opener { InputStream open(); }

    private static StreamingResponseBody stream(Opener opener) {
        InputStream in = opener.open();   // open before the response is committed, so a missing object is still a clean 404
        return out -> { try (in) { in.transferTo(out); } };
    }

    /**
     * @return {start, end} for a satisfiable single range, {} (empty) to ignore the header (multiple ranges / not bytes),
     *         or null when unsatisfiable (416).
     */
    static long[] parseRange(String header, long size) {
        if (!header.startsWith("bytes=") || header.contains(",")) return new long[0];
        String spec = header.substring(6).trim();
        int dash = spec.indexOf('-');
        if (dash < 0) return new long[0];
        try {
            String a = spec.substring(0, dash).trim(), b = spec.substring(dash + 1).trim();
            long start, end;
            if (a.isEmpty()) {                       // bytes=-500 → last 500 bytes
                long suffix = Long.parseLong(b);
                if (suffix <= 0) return null;
                start = Math.max(0, size - suffix);
                end = size - 1;
            } else {
                start = Long.parseLong(a);
                end = b.isEmpty() ? size - 1 : Math.min(Long.parseLong(b), size - 1);
            }
            if (start >= size || start > end) return null;
            return new long[]{start, end};
        } catch (NumberFormatException e) {
            return new long[0];
        }
    }

    static Map<String, Object> view(FileView v) {
        FileRecord root = v.root(), cur = v.current();
        String base = "/api/files/" + root.getId();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", root.getId());
        m.put("filename", root.getOriginalFilename());
        m.put("contentType", cur.getContentType());
        m.put("sizeBytes", cur.getSizeBytes());
        m.put("sha256", cur.getChecksumSha256());
        m.put("version", cur.getVersion());
        m.put("versionCount", v.versionCount());
        m.put("tags", root.getTags());
        m.put("metadata", root.getMetadata());
        m.put("owner", root.getUploadedBy());
        m.put("storage", cur.getStorageProvider());
        m.put("hasThumbnail", cur.getThumbnailPath() != null);
        m.put("createdAt", root.getCreatedAt());
        m.put("updatedAt", cur.getCreatedAt().isAfter(root.getUpdatedAt()) ? cur.getCreatedAt() : root.getUpdatedAt());
        Map<String, String> links = new LinkedHashMap<>();
        links.put("self", base);
        links.put("content", base + "/content");
        if (FilePolicy.PREVIEWABLE.contains(cur.getContentType())) links.put("preview", base + "/preview");
        if (cur.getThumbnailPath() != null) links.put("thumbnail", base + "/thumbnail");
        links.put("versions", base + "/versions");
        m.put("_links", links);
        return m;
    }

    private static Map<String, Object> versionView(FileRecord f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("version", f.getVersion());
        m.put("filename", f.getOriginalFilename());
        m.put("contentType", f.getContentType());
        m.put("sizeBytes", f.getSizeBytes());
        m.put("sha256", f.getChecksumSha256());
        m.put("uploadedBy", f.getUploadedBy());
        m.put("createdAt", f.getCreatedAt());
        m.put("content", "/api/files/" + f.fileId() + "/content?version=" + f.getVersion());
        return m;
    }

    private static Map<String, Object> logView(AccessLogEntry e) {
        return Map.of("action", e.getAction(), "actor", String.valueOf(e.getActor()),
            "ip", String.valueOf(e.getIpAddress()), "at", e.getAccessedAt());
    }
}
