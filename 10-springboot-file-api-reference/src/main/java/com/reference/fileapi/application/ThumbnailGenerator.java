package com.reference.fileapi.application;

import net.coobird.thumbnailator.Thumbnails;
import net.coobird.thumbnailator.geometry.Positions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;

/** Square, center-cropped JPEG thumbnails. Failure never fails the upload — the file just has no thumbnail. */
@Component
public class ThumbnailGenerator {

    private static final Logger log = LoggerFactory.getLogger(ThumbnailGenerator.class);
    private static final Set<String> SUPPORTED = Set.of("image/jpeg", "image/png", "image/gif");   // ImageIO readers in the JDK

    private final int size;

    public ThumbnailGenerator(@Value("${app.files.thumbnail-size:300}") int size) { this.size = size; }

    public boolean supports(String contentType) { return SUPPORTED.contains(contentType); }

    public Optional<Path> generate(Path image) {
        Path out = null;
        try {
            out = Files.createTempFile("thumb-", ".jpg");
            Thumbnails.of(image.toFile()).size(size, size).crop(Positions.CENTER)
                .imageType(java.awt.image.BufferedImage.TYPE_INT_RGB)          // JPEG has no alpha channel
                .outputFormat("jpg").outputQuality(0.85).toFile(out.toFile());
            return Optional.of(out);
        } catch (IOException | RuntimeException e) {   // corrupt image, unsupported variant, decompression bomb guard…
            log.warn("Thumbnail generation failed: {}", e.getMessage());
            ContentInspector.deleteQuietly(out);
            return Optional.empty();
        }
    }
}
