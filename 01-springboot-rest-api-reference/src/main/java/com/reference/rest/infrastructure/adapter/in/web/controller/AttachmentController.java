package com.reference.rest.infrastructure.adapter.in.web.controller;

import com.reference.rest.application.service.AttachmentService;
import com.reference.rest.infrastructure.adapter.out.persistence.entity.FileUploadEntity;
import com.reference.rest.infrastructure.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Attachments", description = "Multipart file upload and download for products")
public class AttachmentController {

    public record AttachmentResponse(UUID id, String name, String contentType, Long size, Instant uploadedAt, String downloadUrl) {
        static AttachmentResponse of(FileUploadEntity f) {
            return new AttachmentResponse(f.getId(), f.getOriginalName(), f.getContentType(), f.getFileSize(),
                f.getCreatedAt(), "/api/v1/files/" + f.getId());
        }
    }

    private final AttachmentService attachments;
    private final CurrentUser currentUser;

    public AttachmentController(AttachmentService attachments, CurrentUser currentUser) {
        this.attachments = attachments;
        this.currentUser = currentUser;
    }

    @PostMapping(value = "/api/v1/products/{id}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
    @Operation(summary = "Upload a product attachment", description = "Allowed types and max size come from app.storage.*; type is sniffed from content.")
    public ResponseEntity<AttachmentResponse> upload(@PathVariable UUID id, @RequestPart("file") MultipartFile file) {
        FileUploadEntity saved = attachments.attachToProduct(id, file, currentUser.requireId());
        return ResponseEntity.created(URI.create("/api/v1/files/" + saved.getId())).body(AttachmentResponse.of(saved));
    }

    @GetMapping("/api/v1/products/{id}/attachments")
    @Operation(summary = "List a product's attachments")
    public List<AttachmentResponse> list(@PathVariable UUID id) {
        return attachments.listForProduct(id).stream().map(AttachmentResponse::of).toList();
    }

    @GetMapping("/api/v1/files/{fileId}")
    @Operation(summary = "Download an attachment")
    public ResponseEntity<Resource> download(@PathVariable UUID fileId) {
        FileUploadEntity f = attachments.get(fileId);
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(f.getContentType()))
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(f.getOriginalName()).build().toString())
            .header("X-Content-Type-Options", "nosniff")
            .body(new FileSystemResource(attachments.path(f)));
    }

    @DeleteMapping("/api/v1/files/{fileId}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Delete an attachment")
    public ResponseEntity<Void> delete(@PathVariable UUID fileId) {
        attachments.delete(fileId);
        return ResponseEntity.noContent().build();
    }
}
