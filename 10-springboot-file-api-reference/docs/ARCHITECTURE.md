# Architecture — File API

Secure uploads and downloads on RustFS, S3, Azure Blob or local disk: type detection, virus scanning, versioning, thumbnails, ranges and presigned URLs.

## Components

```mermaid
flowchart LR
  C[Client] -->|multipart| FC[FileController]
  FC --> FS[FileService]
  FS --> CI[ContentInspector<br/>spool + SHA-256 + Tika]
  FS --> POL[FilePolicy<br/>allow-list, names, tags]
  FS --> AV[VirusScanner<br/>ClamAV INSTREAM]
  FS --> TH[ThumbnailGenerator]
  FS --> ST[FileStoragePort]
  ST --> M[(RustFS / S3)] & AZ[(Azure Blob)] & LO[(Local disk)]
  FS --> DB[(file_metadata, file_access_log, pending_uploads)]
  C -. presigned PUT/GET .-> M
```

Package layout: domain/ (file versions, access log, pending uploads) · application/ (FileService, FilePolicy, ContentInspector, ThumbnailGenerator) · storage/ (port + MinIO/S3, Azure, local) · scan/ (ClamAV) · api/

Cross-cutting pieces shared by every project in the collection: JWT authentication filter and rate limiter
in front of the controllers, a global exception handler that turns every error into RFC 9457 Problem
Details, Flyway migrations as the only source of schema changes, and Micrometer metrics exported for Prometheus.

## Main flow

```mermaid
sequenceDiagram
  participant C as Client
  participant F as FileService
  participant T as Temp file
  participant V as ClamAV
  participant S as Storage
  participant DB as PostgreSQL
  C->>F: POST /api/files (multipart)
  F->>T: stream + SHA-256
  F->>F: size check, Tika type detection, allow-list
  F->>V: INSTREAM scan
  alt infected
    V-->>C: 422 malware detected
  end
  F->>S: put files/{id}/v1/{versionId}
  F->>S: put thumbnails/{id}/v1.jpg (images)
  F->>DB: insert metadata + access log
  alt DB insert fails
    F->>S: delete written objects (compensation)
  end
  F-->>C: 201 Location /api/files/{id}
```

## Design decisions

- **Never trust the client's file name or Content-Type**: keys are generated, names are sanitised and only used for `Content-Disposition`, types are sniffed from the bytes.
- **Spool to disk** instead of `getBytes()`: memory stays flat whatever the upload size.
- **Fail closed** when the virus scanner is down (configurable), because accepting unscanned files is a security decision.
- **Storage behind a port**: the same code runs on RustFS, S3, Azure or disk; RustFS and S3 share one adapter.
- **Presigned uploads** keep large transfers off the application servers, but the file only becomes visible after `/complete` re-runs every check.

## Data

Schema changes live in `src/main/resources/db/migration` (Flyway, applied at startup, never edited once
released). Hibernate only validates the schema (`ddl-auto: validate`).
