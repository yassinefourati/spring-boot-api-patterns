# 10 · File API

Secure uploads and downloads on RustFS, S3, Azure Blob or local disk: type detection, virus scanning, versioning, thumbnails, ranges and presigned URLs.

Part of the [Spring API reference collection](../README.md) — Java 21, Spring Boot 3.3, PostgreSQL + Flyway,
JWT security, Problem Details errors, OpenAPI, Micrometer/Prometheus, Testcontainers, Docker and Kubernetes.

## What it shows

- **Upload pipeline**: stream to a temp file while computing SHA-256 → size check → **type detected from the bytes** (Apache Tika) → allow-list → **ClamAV scan** → store under an app-generated key → **thumbnail** for JPEG/PNG/GIF → metadata row → access log. Storage writes are rolled back if the database insert fails
- **Storage providers** switched by configuration: `minio` (default; any S3-compatible server, here RustFS), `s3`, `azure`, `local`
- **Versioning**: new versions keep the file id; download any version
- **Downloads** with `ETag` / `If-None-Match` (304) and single **byte ranges** (206/416); RFC 5987 file names
- **Preview** only for safe types (images, PDF, plain text) with a sandboxing CSP; SVG/HTML are never accepted
- **Presigned URLs**: time-limited download links, and **direct-to-bucket uploads** for large files (`/api/files/uploads` → PUT → `/complete`, same checks as multipart)
- **Integrity check**: re-hash stored bytes and compare with the recorded checksum
- **Ownership**: users see only their files (others' files answer 404), ADMIN sees all; tags, metadata and search

## Quick start

```bash
docker compose -f docker/docker-compose.yml up --build      # app + postgres + rustfs
```

| What | URL |
|---|---|
| API + Swagger | http://localhost:8090/swagger-ui.html |
| RustFS console | http://localhost:9001/rustfs/console/ (minioadmin / minioadmin) |

Get a token with `POST /api/v1/auth/token`, then send `Authorization: Bearer <token>`.

| User | Password | Roles |
|---|---|---|
| `admin` | `Admin@123!` | ADMIN, USER |
| `alice` | `Alice@123!` | USER |
| `bob` | `Bob@123!` | USER |

Passwords come from `ADMIN_PASSWORD`, `ALICE_PASSWORD`, `BOB_PASSWORD` (defaults above). They are for local use only.

## API

### Endpoints (any user; ADMIN sees all files)

| Method | Path | What |
|---|---|---|
| POST | `/api/files` | multipart `file` + optional `tags` → 201 + `Location` |
| GET | `/api/files?q=&tag=&owner=` | my files (ADMIN: anyone's / `owner`) |
| GET | `/api/files/{id}[?version=n]` | metadata + `_links` |
| GET | `/api/files/{id}/content[?version=n]` | download (`Range`, `If-None-Match`) |
| GET | `/api/files/{id}/preview` | inline view (images, PDF, text) |
| GET | `/api/files/{id}/thumbnail` | 300×300 JPEG |
| POST | `/api/files/{id}/versions` | upload a new version |
| GET | `/api/files/{id}/versions` | version list |
| PATCH | `/api/files/{id}` | rename, tags, metadata |
| DELETE | `/api/files/{id}` | delete all versions and objects (owner or ADMIN) |
| GET | `/api/files/{id}/verify[?sha256=]` | integrity check |
| GET | `/api/files/{id}/download-url?ttlMinutes=` | presigned GET (501 for `local`) |
| POST | `/api/files/uploads` → PUT → POST `/api/files/uploads/{uploadId}/complete` | direct upload |
| GET | `/api/files/{id}/access-log` | who did what |

Status codes: 400 empty file / bad tags, 413 too large, 415 type not allowed or not previewable, 422 malware, 503 scanner unavailable (fail-closed), 404 not found *or not yours*.

### Example

```bash
TOKEN=$(curl -s -X POST http://localhost:8090/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}' | jq -r .accessToken)
ADMIN=$(curl -s -X POST http://localhost:8090/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"Admin@123!"}' | jq -r .accessToken)
```

```bash
curl -s -X POST http://localhost:8090/api/files -H "Authorization: Bearer $TOKEN" \
  -F file=@photo.jpg -F tags=holiday -F tags=2024
curl -s -O -J http://localhost:8090/api/files/<id>/content -H "Authorization: Bearer $TOKEN"
curl -s -H 'Range: bytes=0-1023' http://localhost:8090/api/files/<id>/content -H "Authorization: Bearer $TOKEN" -o first-kb.bin

# Large file, straight to the bucket
INIT=$(curl -s -X POST http://localhost:8090/api/files/uploads -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"filename":"big.zip","contentType":"application/zip","size":524288000}')
curl -X PUT -H 'Content-Type: application/zip' --upload-file big.zip "$(echo $INIT | jq -r .uploadUrl)"
curl -s -X POST http://localhost:8090/api/files/uploads/$(echo $INIT | jq -r .uploadId)/complete -H "Authorization: Bearer $TOKEN"
```

## Project layout

`src/main/java/com/reference/...`: domain/ (file versions, access log, pending uploads) · application/ (FileService, FilePolicy, ContentInspector, ThumbnailGenerator) · storage/ (port + MinIO/S3, Azure, local) · scan/ (ClamAV) · api/

## Tests

```bash
mvn test      # unit tests
mvn verify    # + integration tests, needs Docker
```

Unit: ClamAV INSTREAM protocol against a fake clamd, range parsing, file name/tag policy, Content-Disposition. Integration (Testcontainers PostgreSQL + RustFS): upload/download/ETag/ranges/verify, thumbnails and preview, type detection, versions, ownership, presigned download and direct upload.

## More documentation

| Document | Contents |
|---|---|
| [**User guide**](USER_GUIDE.md) | Step-by-step scenarios for beginners and a full reference of every endpoint, input rule, response and error |
| [Architecture](docs/ARCHITECTURE.md) | Components, sequence diagram, design decisions |
| [Security](docs/SECURITY.md) | Authentication, authorization matrix, threats and mitigations, production checklist |
| [Deployment](docs/DEPLOYMENT.md) | Docker, Compose, Kubernetes, configuration reference, health and metrics |
| [Troubleshooting](docs/TROUBLESHOOTING.md) | Symptoms, causes and fixes |
| Swagger UI | http://localhost:8090/swagger-ui.html (when running) |
