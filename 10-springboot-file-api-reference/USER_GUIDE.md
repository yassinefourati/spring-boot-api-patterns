# User guide — 10 · File API

Upload, download, preview, version and share files. Files are checked (real type, viruses), stored in object storage (RustFS, an S3-compatible server, by default; S3, Azure or local disk by configuration), and each user only sees their own.

**Two ways to read this guide**

- **New to APIs?** Read [Part 1 — Basics](#part-1--basics-read-this-first-if-you-are-new-to-apis), then follow the step-by-step
  scenarios in Part 2. Copy each command into a terminal as you go.
- **Developer?** Jump to Part 3, the reference: every endpoint, every input rule, every response and error, with an
  example for each case.

## Contents

1. [Part 1 — Basics](#part-1--basics-read-this-first-if-you-are-new-to-apis)
2. [Part 2 — What happens to an upload](#part-2--what-happens-to-an-upload)
3. [Part 3 — Scenarios](#part-3--scenarios)
4. [Part 4 — Endpoint reference](#part-4--endpoint-reference)
5. [Part 5 — Errors and FAQ](#part-5--errors-and-faq)

## Part 1 — Basics (read this first if you are new to APIs)

### 1.1 What you need

| Tool | Why | Get it |
|---|---|---|
| Docker Desktop | Starts the service and its database with one command | docker.com |
| A terminal | To run the examples. macOS/Linux: the built-in terminal. Windows: **Git Bash** or **WSL** (the examples use bash syntax; PowerShell's `curl` behaves differently) | built in / git-scm.com |
| `curl` | Sends HTTP requests; every example in this guide uses it | built in on macOS/Linux, included in Git Bash |
| `jq` (optional) | Pretty-prints JSON and extracts values such as the token | jqlang.github.io/jq |


Prefer clicking to typing? Open **Swagger UI** at http://localhost:8090/swagger-ui.html: every endpoint is listed with a
**Try it out** button. Click **Authorize** first and paste your token (see 1.3).
To see the stored objects themselves, open the RustFS console: http://localhost:9001/rustfs/console/ (minioadmin / minioadmin) → bucket `file-api-uploads`.

### 1.2 Start the service

From this project's folder:

```bash
docker compose -f docker/docker-compose.yml up --build
```

Wait until the log shows `Started ...Application`. Check it is alive:

```bash
curl http://localhost:8090/actuator/health
# {"status":"UP"}
```

Stop it with `Ctrl+C` (add `-d` to run it in the background, and `docker compose -f docker/docker-compose.yml down` to stop).

### 1.3 Log in and get a token

Almost every call needs a **token**: a long string that proves who you are. You get it by sending a username and
password once, then you attach it to every request in the `Authorization` header.

```bash
curl -s -X POST http://localhost:8090/api/v1/auth/token \
  -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}'
```

Response `200`:

```json
{ "accessToken": "eyJhbGciOiJIUzI1NiJ9…", "tokenType": "Bearer", "expiresAt": "2026-12-21T18:45:00Z" }
```

Save it in a variable so the other examples can use it (one for a normal user, one for an admin):

```bash
TOKEN=$(curl -s -X POST http://localhost:8090/api/v1/auth/token -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"Alice@123!"}' | jq -r .accessToken)
ADMIN=$(curl -s -X POST http://localhost:8090/api/v1/auth/token -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"Admin@123!"}' | jq -r .accessToken)
```

Then send it with every call: `-H "Authorization: Bearer $TOKEN"`.

| Login problem | Response |
|---|---|
| Wrong username or password | `401` `authentication-failed` |
| Missing username or password | `400` `validation-error` |
| More than 5 attempts in a minute | `429` |

The token is valid for **15 minutes**. When it expires you get `401` — just log in again.

**Who can do what** — every user has one or more **roles**. In the reference sections below, "Who" says which role an
endpoint needs:

| User | Password | Roles |
|---|---|---|
| `admin` | `Admin@123!` | ADMIN, USER |
| `alice` | `Alice@123!` | USER |
| `bob` | `Bob@123!` | USER |

### 1.4 Reading a response

Every response has a **status code** (a number) and usually a **JSON body**.

| Code | Meaning | What to do |
|---|---|---|
| `200 OK` | Worked; the body has the result | — |
| `201 Created` | Something new was created; the `Location` header has its URL | Keep the `id` from the body |
| `202 Accepted` | Accepted for processing in the background | Check the result later (the reference says how) |
| `204 No Content` | Worked; nothing to return (typical for delete) | — |
| `400 Bad Request` | Your input is wrong (missing field, bad format) | Read `errors` in the body: it lists each wrong field |
| `401 Unauthorized` | No token, wrong/expired token, or wrong password | Log in again; check the `Authorization: Bearer …` header |
| `403 Forbidden` | Valid token, but your role is not allowed | Use an account with the right role |
| `404 Not Found` | That id/path does not exist (or is not yours) | Check the id |
| `409 Conflict` | Clashes with existing data (duplicate, changed by someone else, wrong state) | Read `detail`; reload and retry if it was a concurrent change |
| `413 Content Too Large` | Body/file too big | Send less |
| `415 Unsupported Media Type` | Wrong `Content-Type` or file type | Use the type the endpoint expects |
| `422 Unprocessable Content` | Input is well-formed but breaks a business rule | Read `detail` / `errorCode` |
| `429 Too Many Requests` | Rate limit hit | Wait the seconds in the `Retry-After` header |
| `500 Internal Server Error` | Bug or outage on the server | Retry later; give the `traceId` to support |
| `503 Service Unavailable` | A dependency (broker, scanner, storage) is down | Retry later |

**Error body** — every error looks like this (standard "Problem Details" format, RFC 9457):

```json
{
  "type": "https://api.reference.com/errors/validation-error",
  "title": "Validation Failed",
  "status": 400,
  "detail": "One or more fields are invalid",
  "instance": "/api/…",
  "errors": { "email": "must be a well-formed email address" },
  "timestamp": "2026-12-21T18:30:00Z",
  "traceId": "6f1c…"
}
```

`title` and `detail` are for humans, `type` (and `errorCode` where present) are stable for programs, `errors` appears
only for validation problems, `traceId` identifies the request in the server logs.

### 1.5 Limits that apply to everyone

| Limit | Value | Response when exceeded |
|---|---|---|
| Login attempts | 5 per minute per client | `429` + `Retry-After` |
| All other calls | 100 per minute per client | `429` + `Retry-After` |
| Token lifetime | 15 minutes | `401` |

Every response also carries `X-RateLimit-Remaining` so you can see how many calls you have left this minute.


## Part 2 — What happens to an upload

1. The file is streamed to a temporary file while its **SHA-256 checksum** is computed (memory use stays small).
2. Its **real type** is detected from the content — renaming `virus.exe` to `invoice.pdf` does not fool it.
3. The type must be on the allow-list: JPEG, PNG, GIF, WebP, PDF, plain text, CSV, JSON, ZIP, Word (.docx), Excel (.xlsx).
4. It is **scanned for viruses** (when scanning is enabled).
5. It is stored under a generated key (your file name is only kept as metadata).
6. JPEG/PNG/GIF images get a **300×300 thumbnail**.
7. The metadata is saved and the upload is written to the file's **access log**.

If any step fails nothing is kept. Maximum size: **100 MB** per file (use *direct upload*, scenario F, for bigger files).

---

## Part 3 — Scenarios

### Scenario A — Upload, find, download

```bash
R=$(curl -s -X POST http://localhost:8090/api/files -H "Authorization: Bearer $TOKEN" \
  -F file=@holiday.jpg -F tags=holiday -F tags=2026)
echo "$R" | jq .
FILE=$(echo "$R" | jq -r .id)
```

```json
{ "id": "2b7f…", "filename": "holiday.jpg", "contentType": "image/jpeg", "sizeBytes": 482113,
  "sha256": "9f86d08…", "version": 1, "versionCount": 1, "tags": ["holiday","2026"], "metadata": {},
  "owner": "alice", "storage": "MINIO", "hasThumbnail": true, "createdAt": "…", "updatedAt": "…",
  "_links": { "self": "/api/files/2b7f…", "content": "/api/files/2b7f…/content", "preview": "/api/files/2b7f…/preview",
              "thumbnail": "/api/files/2b7f…/thumbnail", "versions": "/api/files/2b7f…/versions" } }
```

(`"storage": "MINIO"` is the name of the S3-compatible provider setting; RustFS uses it too.)

```bash
curl -s 'http://localhost:8090/api/files?q=holiday' -H "Authorization: Bearer $TOKEN" | jq '.content[] | {id, filename}'
curl -s 'http://localhost:8090/api/files?tag=2026' -H "Authorization: Bearer $TOKEN" | jq .totalElements
curl -s -OJ http://localhost:8090/api/files/$FILE/content -H "Authorization: Bearer $TOKEN"     # saves holiday.jpg
```

### Scenario B — Look at it in the browser

- `GET /api/files/{id}/preview` shows images, PDFs and text inline (other types: `415`, use `/content`).
- `GET /api/files/{id}/thumbnail` returns the 300×300 JPEG.

(The browser needs the token, so in a web app fetch these with `Authorization` and show the blob, or use a
presigned link — scenario E.)

### Scenario C — Resume a big download / save bandwidth

```bash
# Only the first megabyte
curl -s -H 'Range: bytes=0-1048575' http://localhost:8090/api/files/$FILE/content -H "Authorization: Bearer $TOKEN" -o part1
# The rest
curl -s -H 'Range: bytes=1048576-' http://localhost:8090/api/files/$FILE/content -H "Authorization: Bearer $TOKEN" -o part2
# Last 500 bytes
curl -s -H 'Range: bytes=-500' http://localhost:8090/api/files/$FILE/content -H "Authorization: Bearer $TOKEN" -o tail

# Download only if it changed since last time (send the ETag you got before)
curl -s -i -H 'If-None-Match: "9f86d08…"' http://localhost:8090/api/files/$FILE/content -H "Authorization: Bearer $TOKEN"
# HTTP/1.1 304 Not Modified   (no body)
```

`curl -C - -O …` uses ranges automatically to resume an interrupted download.

### Scenario D — Keep versions of a document

```bash
curl -s -X POST http://localhost:8090/api/files/$FILE/versions -H "Authorization: Bearer $TOKEN" -F file=@holiday-edited.jpg | jq '{version, versionCount}'
curl -s http://localhost:8090/api/files/$FILE/versions -H "Authorization: Bearer $TOKEN" | jq .
curl -s -o old.jpg "http://localhost:8090/api/files/$FILE/content?version=1" -H "Authorization: Bearer $TOKEN"
```

The file id never changes; `GET /api/files/{id}` always describes the newest version, `?version=n` an older one.

### Scenario E — Share a temporary link

```bash
curl -s "http://localhost:8090/api/files/$FILE/download-url?ttlMinutes=15" -H "Authorization: Bearer $TOKEN" | jq .
# {"url":"http://localhost:9000/file-api-uploads/files/…?X-Amz-Signature=…","expiresAt":"…"}
```

Anyone with the link can download that one file — **without** a token — until it expires (1–60 minutes). Creating
the link is recorded in the access log.

### Scenario F — Upload a very large file directly to storage

```bash
# 1. Ask for an upload slot
INIT=$(curl -s -X POST http://localhost:8090/api/files/uploads -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d "{\"filename\":\"backup.zip\",\"contentType\":\"application/zip\",\"size\":$(stat -c%s backup.zip),\"tags\":[\"backup\"]}")
# 2. PUT the bytes straight to RustFS/S3 (does not go through the API; no token needed, the URL is signed)
curl -X PUT -H 'Content-Type: application/zip' --upload-file backup.zip "$(echo "$INIT" | jq -r .uploadUrl)"
# 3. Tell the API you are done — it now runs every check (type, size, virus scan, checksum)
curl -s -X POST http://localhost:8090/api/files/uploads/$(echo "$INIT" | jq -r .uploadId)/complete -H "Authorization: Bearer $TOKEN" | jq .
```

(macOS: `stat -f%z backup.zip`.) To add a new **version** this way, include `"parentId":"<file id>"` in step 1.
Slots expire (15 minutes by default, `ttlMinutes` up to 60); unused uploads are cleaned up automatically.

### Scenario G — Prove a file was not altered

```bash
curl -s "http://localhost:8090/api/files/$FILE/verify?sha256=$(sha256sum holiday.jpg | cut -d' ' -f1)" -H "Authorization: Bearer $TOKEN" | jq .
# {"intact":true,"matchesExpected":true,"recordedSha256":"…","actualSha256":"…",…}
```

`intact` compares the stored bytes with the checksum taken at upload; `matchesExpected` compares with the value you sent.

### Scenario H — Organise and clean up

```bash
curl -s -X PATCH http://localhost:8090/api/files/$FILE -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"filename":"Lisbon 2026.jpg","tags":["holiday","lisbon"],"metadata":{"camera":"X100V","album":"Portugal"}}' | jq .
curl -s http://localhost:8090/api/files/$FILE/access-log -H "Authorization: Bearer $TOKEN" | jq .
curl -s -X DELETE http://localhost:8090/api/files/$FILE -H "Authorization: Bearer $TOKEN" -i | head -1   # 204, all versions removed
```

### Scenario I — Admin oversight

```bash
curl -s 'http://localhost:8090/api/files?owner=alice' -H "Authorization: Bearer $ADMIN" | jq .totalElements
curl -s 'http://localhost:8090/api/files' -H "Authorization: Bearer $ADMIN" | jq '.content[] | {filename, owner}'   # everyone's
```

---

## Part 4 — Endpoint reference

All endpoints need a token. **Owner** = the user who uploaded the file; ADMIN can act on every file. For anybody else
a file answers `404` (as if it did not exist), so ids cannot be probed.

| Method & path | Input | Success | Errors |
|---|---|---|---|
| `POST /api/files` | multipart: `file` (required), `tags` (repeat the field; max 20, each 1–50 of letters, digits, `_`, `-`) | `201` + `Location`, file view | `400` no/empty file, bad tag · `413` too large · `415` type not allowed · `422` malware · `503` scanner down |
| `GET /api/files` | `q` (name contains), `tag`, `owner` (ADMIN only), `page`, `size` 1–100 | `200` page of file views, newest first | `400` |
| `GET /api/files/{id}` | `version` optional | `200` file view, `ETag` header | `404` |
| `GET /api/files/{id}/versions` | — | `200 [ {version, filename, contentType, sizeBytes, sha256, uploadedBy, createdAt, content} ]` newest first | `404` |
| `POST /api/files/{id}/versions` | multipart `file` | `201` file view (new `version`) | as upload · `404` · `409` two versions uploaded at the same moment — retry |
| `GET /api/files/{id}/content` | `version`; headers `Range`, `If-None-Match` | `200` bytes as attachment · `206` partial · `304` unchanged | `404` · `416` range outside the file |
| `GET /api/files/{id}/preview` | `version` | `200` inline for JPEG/PNG/GIF/WebP/PDF/text | `404` · `415` not previewable |
| `GET /api/files/{id}/thumbnail` | `version` | `200` JPEG 300×300 | `404` none (not an image, or a WebP) |
| `GET /api/files/{id}/verify` | `version`, `sha256` (64 hex chars) optional | `200 {fileId, version, recordedSha256, actualSha256, intact, matchesExpected?}` | `400` bad sha256 · `404` |
| `GET /api/files/{id}/download-url` | `version`, `ttlMinutes` 1–60 (default 15) | `200 {url, expiresAt}` | `404` · `501` storage is local disk |
| `PATCH /api/files/{id}` | any of `filename` (1–255), `tags` (replaces all), `metadata` (replaces all; ≤50 keys, key ≤100, value ≤1000) | `200` file view | `400` · `404` |
| `DELETE /api/files/{id}` | — | `204` every version, thumbnail and log entry removed | `404` |
| `GET /api/files/{id}/access-log` | `page`, `size` ≤200 | `200` page `{action, actor, ip, at}` newest first | `404` |
| `POST /api/files/uploads` | `filename` (required), `contentType`, `size` (> 0, ≤ max), `tags`, `parentId` (new version of that file), `ttlMinutes` 1–60 | `201 {uploadId, uploadUrl, method:"PUT", headers, expiresAt}` | `400` · `404` parent · `413` size · `415` declared type · `501` local storage |
| `POST /api/files/uploads/{uploadId}/complete` | — | `201` file view | `404` unknown/not yours · `409` nothing uploaded yet · `410` slot expired · `413`/`415`/`422`/`503` as upload |

Response headers on downloads: `Content-Type` (detected type), `Content-Disposition` (original name, UTF-8 safe),
`Content-Length`, `ETag` (the SHA-256), `Accept-Ranges: bytes`, `X-Content-Type-Options: nosniff`, `Cache-Control`.
Previews also send `Content-Security-Policy: sandbox`, so a file can never run scripts in your browser.

Access-log actions: `UPLOAD`, `NEW_VERSION`, `DOWNLOAD`, `DOWNLOAD_RANGE`, `PREVIEW`, `PRESIGNED_URL`, `UPDATE`.

---

## Part 5 — Errors and FAQ

**"File type application/x-msdownload is not allowed".** The content is not what the name says. Only the types in
Part 2 are accepted; the allow-list is configurable (`app.files.allowed-content-types`).

**413 for a file under 100 MB.** The whole request (file + fields) is limited to 101 MB, and an admin may have set a
lower `MAX_FILE_SIZE`. For big files use direct upload.

**503 "Virus scanner unavailable".** Scanning is on and ClamAV is down. Uploads are refused rather than accepted
unscanned (configurable with `VIRUS_SCAN_FAIL_OPEN`). Retry later.

**My presigned link says "SignatureDoesNotMatch" / "Request has expired".** The link was changed or is older than its
lifetime; create a new one. For direct uploads, send exactly the `Content-Type` you declared.

**Why no thumbnail for my WebP image?** The Java image library used does not read WebP; the file itself is stored fine.

**Can I see another user's file if I know its id?** No — you get `404`. Only the owner and admins can.

