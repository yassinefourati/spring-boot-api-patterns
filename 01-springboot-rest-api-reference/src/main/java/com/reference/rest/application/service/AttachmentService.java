package com.reference.rest.application.service;

import com.reference.rest.application.port.in.ProductUseCase;
import com.reference.rest.domain.exception.BusinessException;
import com.reference.rest.domain.exception.ResourceNotFoundException;
import com.reference.rest.infrastructure.adapter.out.persistence.entity.FileUploadEntity;
import com.reference.rest.infrastructure.adapter.out.persistence.repository.FileUploadJpaRepository;
import org.apache.tika.Tika;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Product attachments stored on local disk (see project 10 for object storage).
 * The real content type is sniffed from the bytes, never trusted from the client,
 * and files are stored under random names so user input never reaches the filesystem path.
 */
@Service
@Transactional
public class AttachmentService {

    public static final String ENTITY_PRODUCT = "Product";

    private final FileUploadJpaRepository repo;
    private final ProductUseCase productUseCase;
    private final Tika tika = new Tika();
    private final Path root;
    private final Set<String> allowedTypes;
    private final long maxSize;

    public AttachmentService(FileUploadJpaRepository repo, ProductUseCase productUseCase,
                             @Value("${app.storage.location:./uploads}") String location,
                             @Value("${app.storage.allowed-types}") Set<String> allowedTypes,
                             @Value("${app.storage.max-size-bytes:52428800}") long maxSize) throws IOException {
        this.repo = repo;
        this.productUseCase = productUseCase;
        this.root = Files.createDirectories(Path.of(location).toAbsolutePath().normalize());
        this.allowedTypes = allowedTypes;
        this.maxSize = maxSize;
    }

    public FileUploadEntity attachToProduct(UUID productId, MultipartFile file, UUID uploadedBy) {
        productUseCase.getProductById(productId);   // 404 when the product does not exist
        if (file.isEmpty()) throw new BusinessException("EMPTY_FILE", "File must not be empty");
        if (file.getSize() > maxSize) throw new BusinessException("FILE_TOO_LARGE", "File exceeds " + maxSize + " bytes");

        String storedName = UUID.randomUUID().toString();
        Path target = root.resolve(storedName);
        try (InputStream in = file.getInputStream()) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            String detected = tika.detect(target);
            if (!allowedTypes.contains(detected)) {
                Files.deleteIfExists(target);
                throw new BusinessException("UNSUPPORTED_TYPE", "File type " + detected + " is not allowed");
            }
            FileUploadEntity e = new FileUploadEntity();
            e.setOriginalName(sanitize(file.getOriginalFilename()));
            e.setStoredName(storedName);
            e.setContentType(detected);
            e.setFileSize(Files.size(target));
            e.setStoragePath(target.toString());
            e.setEntityType(ENTITY_PRODUCT);
            e.setEntityId(productId);
            e.setUploadedBy(uploadedBy);
            return repo.save(e);
        } catch (IOException ex) {
            throw new UncheckedIOException("Could not store file", ex);
        }
    }

    @Transactional(readOnly = true)
    public List<FileUploadEntity> listForProduct(UUID productId) {
        return repo.findByEntityTypeAndEntityIdOrderByCreatedAtDesc(ENTITY_PRODUCT, productId);
    }

    @Transactional(readOnly = true)
    public FileUploadEntity get(UUID fileId) {
        return repo.findById(fileId).orElseThrow(() -> new ResourceNotFoundException("File", fileId));
    }

    public Path path(FileUploadEntity file) {
        Path p = root.resolve(file.getStoredName()).normalize();
        if (!p.startsWith(root)) throw new BusinessException("INVALID_PATH", "Invalid file path");
        return p;
    }

    public void delete(UUID fileId) {
        FileUploadEntity file = get(fileId);
        try {
            Files.deleteIfExists(path(file));
        } catch (IOException ex) {
            throw new UncheckedIOException("Could not delete file", ex);
        }
        repo.delete(file);
    }

    private static String sanitize(String name) {
        if (name == null || name.isBlank()) return "file";
        String base = Path.of(name).getFileName().toString();
        return base.replaceAll("[^A-Za-z0-9._ -]", "_");
    }
}
