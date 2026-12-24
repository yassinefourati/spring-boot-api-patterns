package com.reference.fileapi;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.lifecycle.Startables;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@AutoConfigureTestRestTemplate
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "app.rate-limit.login-per-minute=1000",
    "app.rate-limit.api-per-minute=10000",
    "spring.servlet.multipart.max-file-size=1MB",
    "spring.servlet.multipart.max-request-size=2MB"
})
class FileApiIntegrationTest {

    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    static GenericContainer<?> rustfs = new GenericContainer<>("rustfs/rustfs:1.1.0")
        .withEnv("RUSTFS_ACCESS_KEY", "minioadmin")
        .withEnv("RUSTFS_SECRET_KEY", "minioadmin")
        .withExposedPorts(9000)
        .waitingFor(Wait.forHttp("/health").forPort(9000));

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry r) {
        r.add("app.files.storage.provider", () -> "minio");
        r.add("app.files.storage.s3.endpoint", () -> "http://" + rustfs.getHost() + ":" + rustfs.getMappedPort(9000));
        r.add("app.files.storage.s3.bucket", () -> "test-files");
    }

    // Started once and left to Testcontainers to remove at JVM exit, so they outlive the Spring context
    static { Startables.deepStart(postgres, rustfs).join(); }

    @Autowired TestRestTemplate rest;
    private final HttpClient http = HttpClient.newHttpClient();

    // ── helpers ──────────────────────────────────────────────────────────

    private String token(String user, String password) {
        return (String) rest.postForEntity("/api/v1/auth/token", Map.of("username", user, "password", password), Map.class)
            .getBody().get("accessToken");
    }

    private HttpHeaders auth(String user, String password) {
        HttpHeaders h = new HttpHeaders();
        h.setBearerAuth(token(user, password));
        return h;
    }

    private HttpHeaders alice() { return auth("alice", "Alice@123!"); }

    private ResponseEntity<Map> upload(String path, String filename, byte[] content, HttpHeaders auth, String... tags) {
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", new ByteArrayResource(content) { @Override public String getFilename() { return filename; } });
        for (String t : tags) body.add("tags", t);
        HttpHeaders h = new HttpHeaders();
        h.putAll(auth);
        h.setContentType(MediaType.MULTIPART_FORM_DATA);
        return rest.exchange(path, HttpMethod.POST, new HttpEntity<>(body, h), Map.class);
    }

    private static byte[] png() throws Exception {
        BufferedImage img = new BufferedImage(640, 480, BufferedImage.TYPE_INT_ARGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private static String sha256(byte[] b) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
    }

    // ── tests ────────────────────────────────────────────────────────────

    @Test
    void upload_download_with_etag_and_ranges() throws Exception {
        byte[] text = "hello file api\nsecond line\n".getBytes(StandardCharsets.UTF_8);
        ResponseEntity<Map> up = upload("/api/files", "notes.txt", text, alice(), "docs", "q3");
        assertThat(up.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(up.getHeaders().getLocation()).isNotNull();
        assertThat(up.getBody()).containsEntry("contentType", "text/plain").containsEntry("sha256", sha256(text));
        String id = (String) up.getBody().get("id");

        ResponseEntity<byte[]> full = rest.exchange("/api/files/" + id + "/content", HttpMethod.GET, new HttpEntity<>(alice()), byte[].class);
        assertThat(full.getBody()).isEqualTo(text);
        assertThat(full.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION)).contains("attachment").contains("notes.txt");
        String etag = full.getHeaders().getETag();

        HttpHeaders cond = alice();
        cond.setIfNoneMatch(etag);
        assertThat(rest.exchange("/api/files/" + id + "/content", HttpMethod.GET, new HttpEntity<>(cond), byte[].class)
            .getStatusCode()).isEqualTo(HttpStatus.NOT_MODIFIED);

        HttpHeaders range = alice();
        range.set(HttpHeaders.RANGE, "bytes=0-4");
        ResponseEntity<byte[]> part = rest.exchange("/api/files/" + id + "/content", HttpMethod.GET, new HttpEntity<>(range), byte[].class);
        assertThat(part.getStatusCode()).isEqualTo(HttpStatus.PARTIAL_CONTENT);
        assertThat(new String(part.getBody(), StandardCharsets.UTF_8)).isEqualTo("hello");
        assertThat(part.getHeaders().getFirst(HttpHeaders.CONTENT_RANGE)).isEqualTo("bytes 0-4/" + text.length);

        range.set(HttpHeaders.RANGE, "bytes=9999-");
        assertThat(rest.exchange("/api/files/" + id + "/content", HttpMethod.GET, new HttpEntity<>(range), byte[].class)
            .getStatusCode()).isEqualTo(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE);

        Map<String, Object> verify = rest.exchange("/api/files/" + id + "/verify?sha256=" + sha256(text), HttpMethod.GET,
            new HttpEntity<>(alice()), Map.class).getBody();
        assertThat(verify).containsEntry("intact", true).containsEntry("matchesExpected", true);
    }

    @Test
    void image_gets_a_thumbnail_and_preview() throws Exception {
        String id = (String) upload("/api/files", "photo.png", png(), alice()).getBody().get("id");
        ResponseEntity<byte[]> thumb = rest.exchange("/api/files/" + id + "/thumbnail", HttpMethod.GET, new HttpEntity<>(alice()), byte[].class);
        assertThat(thumb.getStatusCode()).isEqualTo(HttpStatus.OK);
        BufferedImage t = ImageIO.read(new java.io.ByteArrayInputStream(thumb.getBody()));
        assertThat(t.getWidth()).isEqualTo(300);
        assertThat(t.getHeight()).isEqualTo(300);

        ResponseEntity<byte[]> preview = rest.exchange("/api/files/" + id + "/preview", HttpMethod.GET, new HttpEntity<>(alice()), byte[].class);
        assertThat(preview.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION)).startsWith("inline");
        assertThat(preview.getHeaders().getFirst("Content-Security-Policy")).contains("sandbox");
    }

    @Test
    void type_is_detected_from_content_not_from_the_name() {
        byte[] exe = new byte[512];
        exe[0] = 'M'; exe[1] = 'Z';                           // Windows executable header, disguised as a PDF
        assertThat(upload("/api/files", "invoice.pdf", exe, alice()).getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(upload("/api/files", "x.svg", "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>"
            .getBytes(StandardCharsets.UTF_8), alice()).getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(upload("/api/files", "empty.txt", new byte[0], alice()).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(upload("/api/files", "big.txt", new byte[2 * 1024 * 1024], alice()).getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
        assertThat(upload("/api/files", "t.txt", "x".getBytes(), alice(), "bad tag!").getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void versions_keep_the_same_file_id() {
        String id = (String) upload("/api/files", "report.txt", "v1".getBytes(), alice()).getBody().get("id");
        ResponseEntity<Map> v2 = upload("/api/files/" + id + "/versions", "report.txt", "version two".getBytes(), alice());
        assertThat(v2.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(v2.getBody()).containsEntry("id", id).containsEntry("version", 2).containsEntry("versionCount", 2);

        List<Map<String, Object>> versions = rest.exchange("/api/files/" + id + "/versions", HttpMethod.GET,
            new HttpEntity<>(alice()), List.class).getBody();
        assertThat(versions).extracting(v -> v.get("version")).containsExactly(2, 1);
        assertThat(rest.exchange("/api/files/" + id + "/content?version=1", HttpMethod.GET, new HttpEntity<>(alice()), String.class)
            .getBody()).isEqualTo("v1");
    }

    @Test
    void users_cannot_see_each_others_files_but_admin_can() {
        String id = (String) upload("/api/files", "private.txt", "secret".getBytes(), alice()).getBody().get("id");
        assertThat(rest.exchange("/api/files/" + id, HttpMethod.GET, new HttpEntity<>(auth("bob", "Bob@123!")), Map.class)
            .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(rest.exchange("/api/files/" + id, HttpMethod.DELETE, new HttpEntity<>(auth("bob", "Bob@123!")), Void.class)
            .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(rest.exchange("/api/files/" + id, HttpMethod.GET, new HttpEntity<>(auth("admin", "Admin@123!")), Map.class)
            .getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(rest.getForEntity("/api/files/" + id, Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        assertThat(rest.exchange("/api/files/" + id, HttpMethod.DELETE, new HttpEntity<>(alice()), Void.class)
            .getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(rest.exchange("/api/files/" + id, HttpMethod.GET, new HttpEntity<>(alice()), Map.class)
            .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void presigned_download_and_direct_upload() throws Exception {
        byte[] text = "direct to bucket".getBytes(StandardCharsets.UTF_8);
        HttpHeaders json = alice();
        json.setContentType(MediaType.APPLICATION_JSON);

        ResponseEntity<Map> init = rest.exchange("/api/files/uploads", HttpMethod.POST, new HttpEntity<>(Map.of(
            "filename", "direct.txt", "contentType", "text/plain", "size", text.length), json), Map.class);
        assertThat(init.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String uploadId = (String) init.getBody().get("uploadId");

        // completing before uploading is a conflict
        assertThat(rest.exchange("/api/files/uploads/" + uploadId + "/complete", HttpMethod.POST, new HttpEntity<>(json), Map.class)
            .getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        HttpResponse<String> put = http.send(HttpRequest.newBuilder(URI.create((String) init.getBody().get("uploadUrl")))
            .header("Content-Type", "text/plain").PUT(HttpRequest.BodyPublishers.ofByteArray(text)).build(),
            HttpResponse.BodyHandlers.ofString());
        assertThat(put.statusCode()).isEqualTo(200);

        ResponseEntity<Map> done = rest.exchange("/api/files/uploads/" + uploadId + "/complete",
            HttpMethod.POST, new HttpEntity<>(json), Map.class);
        assertThat(done.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(done.getBody()).containsEntry("sha256", sha256(text));

        Map<String, Object> link = rest.exchange("/api/files/" + done.getBody().get("id") + "/download-url?ttlMinutes=5",
            HttpMethod.GET, new HttpEntity<>(alice()), Map.class).getBody();
        HttpResponse<byte[]> got = http.send(HttpRequest.newBuilder(URI.create((String) link.get("url"))).GET().build(),
            HttpResponse.BodyHandlers.ofByteArray());
        assertThat(got.statusCode()).isEqualTo(200);
        assertThat(got.body()).isEqualTo(text);
    }
}
