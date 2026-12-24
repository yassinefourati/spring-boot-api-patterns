package com.reference.fileapi.application;

import com.reference.fileapi.domain.*;
import com.reference.fileapi.scan.VirusScanner;
import com.reference.fileapi.storage.FileStoragePort;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

import static com.reference.fileapi.application.FilePolicy.problem;

/**
 * Upload pipeline (same for multipart and presigned uploads):
 *   spool to a temp file while hashing → check size → detect the real type from the bytes → allow-list
 *   → virus scan → store under an app-generated key → thumbnail (images) → metadata row → access log.
 * Storage writes are compensated if the database insert fails, so no orphaned objects are left behind.
 *
 * Authorization: users see only their own files; ADMIN sees all. Someone else's file answers 404,
 * so file ids cannot be probed.
 */
@Service
public class FileService {

    private static final Logger log = LoggerFactory.getLogger(FileService.class);

    public record Actor(String name, boolean admin, String ip, String userAgent) {}

    /** root = first version (file-level tags/metadata), current = requested/latest version (content). */
    public record FileView(FileRecord root, FileRecord current, int versionCount) {}

    public record Content(FileRecord version, long size) {}

    public record DirectUpload(UUID uploadId, URI uploadUrl, String method, Map<String, String> headers, Instant expiresAt) {}

    private final FileRecordRepository files;
    private final AccessLogRepository accessLog;
    private final PendingUploadRepository pending;
    private final FileStoragePort storage;
    private final VirusScanner scanner;
    private final FilePolicy policy;
    private final ContentInspector inspector;
    private final ThumbnailGenerator thumbnails;
    private final TransactionTemplate tx;
    private final boolean scanFailOpen;
    private final Duration presignMaxTtl;
    private final MeterRegistry meters;

    public FileService(FileRecordRepository files, AccessLogRepository accessLog, PendingUploadRepository pending,
                       FileStoragePort storage, VirusScanner scanner, FilePolicy policy, ContentInspector inspector,
                       ThumbnailGenerator thumbnails, TransactionTemplate tx, MeterRegistry meters,
                       @Value("${app.files.virus-scan.fail-open:false}") boolean scanFailOpen,
                       @Value("${app.files.presign-max-ttl:PT1H}") Duration presignMaxTtl) {
        this.files = files;
        this.accessLog = accessLog;
        this.pending = pending;
        this.storage = storage;
        this.scanner = scanner;
        this.policy = policy;
        this.inspector = inspector;
        this.thumbnails = thumbnails;
        this.tx = tx;
        this.scanFailOpen = scanFailOpen;
        this.presignMaxTtl = presignMaxTtl;
        this.meters = meters;
        // Start at 0, otherwise increase() in the alert rule misses the first one after a restart
        for (String result : new String[]{"clean", "infected", "unavailable"}) meters.counter("api.virus_scans", "result", result);
    }

    // ── Upload ───────────────────────────────────────────────────────────

    public FileView upload(MultipartFile file, List<String> tags, Actor actor) {
        List<String> cleanTags = policy.cleanTags(tags);
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("A non-empty 'file' part is required");
        policy.requireSize(file.getSize());
        FileRecord saved = ingest(open(file), policy.cleanFilename(file.getOriginalFilename()), null, 1, cleanTags, actor);
        return new FileView(saved, saved, 1);
    }

    public FileView uploadVersion(UUID fileId, MultipartFile file, Actor actor) {
        FileRecord root = accessibleRoot(fileId, actor);
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("A non-empty 'file' part is required");
        policy.requireSize(file.getSize());
        int next = files.latest(root.getId()).map(FileRecord::getVersion).orElse(0) + 1;
        ingest(open(file), policy.cleanFilename(file.getOriginalFilename()), root.getId(), next, List.of(), actor);
        return view(root.getId(), null, actor);
    }

    private FileRecord ingest(InputStream in, String filename, UUID parentId, int version, List<String> tags, Actor actor) {
        ContentInspector.Spooled spooled = inspector.spool(in);
        Path thumb = null;
        List<String> written = new ArrayList<>();
        try {
            policy.requireSize(spooled.size());
            String type = inspector.detect(spooled.path(), filename);
            policy.requireAllowed(type);
            scan(spooled.path(), filename);

            UUID versionId = UUID.randomUUID();
            UUID fileId = parentId == null ? versionId : parentId;
            String key = "files/" + fileId + "/v" + version + "/" + versionId;
            storage.put(key, spooled.path(), spooled.size(), type);
            written.add(key);

            String thumbKey = null;
            if (thumbnails.supports(type)) {
                thumb = thumbnails.generate(spooled.path()).orElse(null);
                if (thumb != null) {
                    thumbKey = "thumbnails/" + fileId + "/v" + version + ".jpg";
                    storage.put(thumbKey, thumb, java.nio.file.Files.size(thumb), "image/jpeg");
                    written.add(thumbKey);
                }
            }

            FileRecord record = new FileRecord(versionId, parentId, version, filename, type, spooled.size(),
                spooled.sha256(), storage.provider(), key, actor.name(), tags);
            record.setThumbnailPath(thumbKey);
            FileRecord saved = tx.execute(s -> {
                FileRecord r = files.save(record);
                accessLog.save(new AccessLogEntry(fileId, parentId == null ? "UPLOAD" : "NEW_VERSION", actor.name(), actor.ip(), actor.userAgent()));
                return r;
            });
            log.info("Stored {} v{} ({} bytes, {}) for {}", fileId, version, spooled.size(), type, actor.name());
            Counter.builder("api.file_uploads").tag("provider", storage.provider()).tag("result", "stored").register(meters).increment();
            DistributionSummary.builder("api.file_upload_size_bytes").tag("provider", storage.provider())
                .publishPercentileHistogram().register(meters).record(spooled.size());
            return saved;
        } catch (RuntimeException | IOException e) {
            written.forEach(this::deleteQuietly);   // compensation: no orphaned objects
            Counter.builder("api.file_uploads").tag("provider", storage.provider()).tag("result", "rejected").register(meters).increment();
            if (e instanceof IOException io) throw new UncheckedIOException(io);
            throw (RuntimeException) e;
        } finally {
            ContentInspector.deleteQuietly(spooled.path());
            ContentInspector.deleteQuietly(thumb);
        }
    }

    private void scan(Path file, String filename) {
        try {
            VirusScanner.Result r = scanner.scan(file);
            Counter.builder("api.virus_scans").tag("result", r.clean() ? "clean" : "infected").register(meters).increment();
            if (!r.clean()) throw problem(HttpStatus.UNPROCESSABLE_CONTENT, "Upload rejected: malware detected (" + r.threat() + ")");
        } catch (VirusScanner.ScannerUnavailableException e) {
            Counter.builder("api.virus_scans").tag("result", "unavailable").register(meters).increment();
            if (!scanFailOpen) throw problem(HttpStatus.SERVICE_UNAVAILABLE, "Virus scanner unavailable, try again later");
            log.error("Virus scanner unavailable — accepting {} UNSCANNED (fail-open): {}", filename, e.getMessage());
        }
    }

    // ── Direct (presigned) upload ────────────────────────────────────────

    public DirectUpload initiateDirectUpload(String filename, String contentType, long size, List<String> tags,
                                             UUID parentId, Duration ttl, Actor actor) {
        String clean = policy.cleanFilename(filename);
        policy.requireSize(size);
        if (contentType != null) policy.requireAllowed(contentType);   // early check; the real check happens on complete
        List<String> cleanTags = policy.cleanTags(tags);
        if (parentId != null) accessibleRoot(parentId, actor);
        Duration validFor = clamp(ttl);
        UUID uploadId = UUID.randomUUID();
        String key = "incoming/" + uploadId;
        URI url = storage.presignedPut(key, validFor, contentType)
            .orElseThrow(() -> problem(HttpStatus.NOT_IMPLEMENTED, "Storage provider " + storage.provider() + " does not support direct uploads"));
        Instant expires = Instant.now().plus(validFor);
        tx.executeWithoutResult(s -> pending.save(new PendingUpload(uploadId, key, clean, contentType, size, parentId, actor.name(), cleanTags, expires)));
        return new DirectUpload(uploadId, url, "PUT", contentType == null ? Map.of() : Map.of("Content-Type", contentType), expires);
    }

    public FileView completeDirectUpload(UUID uploadId, Actor actor) {
        PendingUpload p = pending.findById(uploadId)
            .filter(u -> u.getRequestedBy().equals(actor.name()) || actor.admin())
            .orElseThrow(() -> new NoSuchElementException("Upload not found: " + uploadId));
        if (p.getExpiresAt().isBefore(Instant.now())) throw problem(HttpStatus.GONE, "Upload " + uploadId + " expired");
        long size = storage.size(p.getStoragePath())
            .orElseThrow(() -> new IllegalStateException("Nothing was uploaded to the URL for " + uploadId + " yet"));
        try {
            policy.requireSize(size);
            FileRecord saved;
            if (p.getParentId() == null) {
                saved = ingest(storage.get(p.getStoragePath()), p.getOriginalFilename(), null, 1, p.getTags(), actor);
            } else {
                int next = files.latest(p.getParentId()).map(FileRecord::getVersion).orElse(0) + 1;
                saved = ingest(storage.get(p.getStoragePath()), p.getOriginalFilename(), p.getParentId(), next, List.of(), actor);
            }
            return view(saved.fileId(), null, actor);
        } finally {
            // accepted or rejected, the staging object and the pending row go away
            deleteQuietly(p.getStoragePath());
            tx.executeWithoutResult(s -> pending.deleteById(uploadId));
        }
    }

    @Scheduled(cron = "0 */15 * * * *")
    public void expireDirectUploads() {
        for (PendingUpload p : pending.findByExpiresAtBefore(Instant.now().minus(Duration.ofMinutes(5)))) {
            deleteQuietly(p.getStoragePath());
            tx.executeWithoutResult(s -> pending.deleteById(p.getId()));
        }
    }

    // ── Read ─────────────────────────────────────────────────────────────

    public FileView view(UUID fileId, Integer version, Actor actor) {
        FileRecord root = accessibleRoot(fileId, actor);
        List<FileRecord> all = files.versions(root.getId());
        FileRecord current = version == null ? all.get(0)
            : all.stream().filter(v -> v.getVersion() == version).findFirst()
                .orElseThrow(() -> new NoSuchElementException("Version " + version + " of " + fileId + " not found"));
        return new FileView(root, current, all.size());
    }

    public List<FileRecord> versions(UUID fileId, Actor actor) {
        return files.versions(accessibleRoot(fileId, actor).getId());
    }

    public Page<FileView> search(String owner, String q, String tag, int page, int size, Actor actor) {
        String effectiveOwner = actor.admin() ? owner : actor.name();
        return files.search(effectiveOwner, blankToNull(q), blankToNull(tag), PageRequest.of(page, size))
            .map(root -> {
                List<FileRecord> all = files.versions(root.getId());
                return new FileView(root, all.get(0), all.size());
            });
    }

    public InputStream open(FileRecord version) { return storage.get(version.getStoragePath()); }

    public InputStream openRange(FileRecord version, long start, long end) { return storage.getRange(version.getStoragePath(), start, end); }

    public InputStream openThumbnail(FileRecord version) {
        if (version.getThumbnailPath() == null) throw new NoSuchElementException("No thumbnail for this file");
        return storage.get(version.getThumbnailPath());
    }

    public void logAccess(FileRecord version, String action, Actor actor) {
        tx.executeWithoutResult(s -> accessLog.save(new AccessLogEntry(version.fileId(), action, actor.name(), actor.ip(), actor.userAgent())));
    }

    public Page<AccessLogEntry> accessLog(UUID fileId, int page, int size, Actor actor) {
        return accessLog.findByFileIdOrderByAccessedAtDesc(accessibleRoot(fileId, actor).getId(), PageRequest.of(page, size));
    }

    public URI presignedDownload(UUID fileId, Integer version, Duration ttl, Actor actor) {
        FileView v = view(fileId, version, actor);
        URI url = storage.presignedGet(v.current().getStoragePath(), clamp(ttl), v.current().getOriginalFilename())
            .orElseThrow(() -> problem(HttpStatus.NOT_IMPLEMENTED, "Storage provider " + storage.provider() + " does not support presigned URLs"));
        logAccess(v.current(), "PRESIGNED_URL", actor);
        return url;
    }

    /** Re-reads the stored bytes and compares their SHA-256 with the value recorded at upload (and optionally the caller's). */
    public Map<String, Object> verify(UUID fileId, Integer version, String expectedSha256, Actor actor) {
        FileView v = view(fileId, version, actor);
        String actual = inspector.sha256(storage.get(v.current().getStoragePath()));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("fileId", fileId);
        m.put("version", v.current().getVersion());
        m.put("recordedSha256", v.current().getChecksumSha256());
        m.put("actualSha256", actual);
        m.put("intact", actual.equals(v.current().getChecksumSha256()));
        if (expectedSha256 != null) m.put("matchesExpected", actual.equalsIgnoreCase(expectedSha256.strip()));
        return m;
    }

    // ── Write ────────────────────────────────────────────────────────────

    public FileView updateAttributes(UUID fileId, String filename, List<String> tags, Map<String, String> metadata, Actor actor) {
        FileRecord root = accessibleRoot(fileId, actor);
        String cleanName = filename == null ? null : policy.cleanFilename(filename);
        List<String> cleanTags = tags == null ? null : policy.cleanTags(tags);
        Map<String, String> cleanMeta = metadata == null ? null : policy.cleanMetadata(metadata);
        tx.executeWithoutResult(s -> {
            FileRecord r = files.findById(root.getId()).orElseThrow();
            if (cleanName != null) r.rename(cleanName);
            if (cleanTags != null) r.retag(cleanTags);
            if (cleanMeta != null) r.replaceMetadata(cleanMeta);
            accessLog.save(new AccessLogEntry(r.getId(), "UPDATE", actor.name(), actor.ip(), actor.userAgent()));
        });
        return view(fileId, null, actor);
    }

    /** Deletes every version and its objects. DB first (the source of truth), then storage, best effort. */
    public void delete(UUID fileId, Actor actor) {
        FileRecord root = accessibleRoot(fileId, actor);
        List<FileRecord> all = files.versions(root.getId());
        tx.executeWithoutResult(s -> files.deleteById(root.getId()));   // versions + access log cascade
        for (FileRecord v : all) {
            deleteQuietly(v.getStoragePath());
            if (v.getThumbnailPath() != null) deleteQuietly(v.getThumbnailPath());
        }
        log.info("Deleted file {} ({} version(s)) by {}", fileId, all.size(), actor.name());
    }

    // ── Helpers ──────────────────────────────────────────────────────────

    private FileRecord accessibleRoot(UUID fileId, Actor actor) {
        FileRecord any = files.findById(fileId).orElseThrow(() -> new NoSuchElementException("File not found: " + fileId));
        FileRecord root = any.getParentId() == null ? any : files.findById(any.getParentId()).orElseThrow();
        if (!actor.admin() && !root.getUploadedBy().equals(actor.name()))
            throw new NoSuchElementException("File not found: " + fileId);   // same answer as "does not exist"
        return root;
    }

    private Duration clamp(Duration ttl) {
        if (ttl == null) return Duration.ofMinutes(15);
        if (ttl.isNegative() || ttl.isZero()) throw new IllegalArgumentException("ttl must be positive");
        return ttl.compareTo(presignMaxTtl) > 0 ? presignMaxTtl : ttl;
    }

    private static InputStream open(MultipartFile file) {
        try {
            return file.getInputStream();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read upload", e);
        }
    }

    private void deleteQuietly(String key) {
        try {
            storage.delete(key);
        } catch (RuntimeException e) {
            log.warn("Could not delete storage object {}: {}", key, e.getMessage());
        }
    }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.strip(); }
}
