package com.reference.fileapi.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FileRecordRepository extends JpaRepository<FileRecord, UUID> {

    /** All versions of a file, newest first. */
    @Query("select f from FileRecord f where f.id = :fileId or f.parentId = :fileId order by f.version desc")
    List<FileRecord> versions(@Param("fileId") UUID fileId);

    default Optional<FileRecord> latest(UUID fileId) { return versions(fileId).stream().findFirst(); }

    @Query("select f from FileRecord f where (f.id = :fileId or f.parentId = :fileId) and f.version = :version")
    Optional<FileRecord> version(@Param("fileId") UUID fileId, @Param("version") int version);

    /** Root rows (one per file); owner == null means all owners (admin). */
    @Query(value = """
        SELECT * FROM file_metadata f
        WHERE f.parent_id IS NULL
          AND (CAST(:owner AS text) IS NULL OR f.uploaded_by = CAST(:owner AS text))
          AND (CAST(:q AS text) IS NULL OR f.original_filename ILIKE '%' || CAST(:q AS text) || '%')
          AND (CAST(:tag AS text) IS NULL OR CAST(:tag AS text) = ANY (f.tags))
        ORDER BY f.created_at DESC""",
        countQuery = """
        SELECT count(*) FROM file_metadata f
        WHERE f.parent_id IS NULL
          AND (CAST(:owner AS text) IS NULL OR f.uploaded_by = CAST(:owner AS text))
          AND (CAST(:q AS text) IS NULL OR f.original_filename ILIKE '%' || CAST(:q AS text) || '%')
          AND (CAST(:tag AS text) IS NULL OR CAST(:tag AS text) = ANY (f.tags))""",
        nativeQuery = true)
    Page<FileRecord> search(@Param("owner") String owner, @Param("q") String q, @Param("tag") String tag, Pageable pageable);
}
