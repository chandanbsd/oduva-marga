package org.oduvamarga.classroom;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

@Component
class CourseFiles {
    private static final byte[] PDF_SIGNATURE = "%PDF-".getBytes(StandardCharsets.US_ASCII);

    private final JdbcClient db;

    CourseFiles(JdbcClient db) {
        this.db = db;
    }

    UUID store(MultipartFile file, boolean pdfRequired) {
        if (file == null || file.isEmpty()) {
            throw ApiErrors.invalid("Choose a file to upload.");
        }
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException failure) {
            throw ApiErrors.invalid("The upload could not be read. Choose the file again.");
        }
        if (pdfRequired && !Arrays.equals(content, 0, Math.min(content.length, PDF_SIGNATURE.length),
                PDF_SIGNATURE, 0, PDF_SIGNATURE.length)) {
            throw ApiErrors.invalid("Choose a valid PDF file.");
        }
        String filename = file.getOriginalFilename() == null ? "" : file.getOriginalFilename()
                .replaceAll("[/\\\\\\p{Cntrl}]", "_").strip();
        if (filename.isBlank()) {
            filename = pdfRequired ? "submission.pdf" : "download";
        }
        if (filename.length() > 200) {
            throw ApiErrors.invalid("Use a filename of 200 characters or fewer.");
        }
        return db.sql("insert into files (name, content) values (:name, :content) returning id")
                .param("name", filename).param("content", content).query(UUID.class).single();
    }

    ResponseEntity<byte[]> download(UUID id) {
        if (id == null) {
            throw ApiErrors.notFound();
        }
        return db.sql("select name, content from files where id = :id").param("id", id)
                .query((row, index) -> ResponseEntity.ok()
                        .contentType(MediaType.APPLICATION_OCTET_STREAM)
                        .cacheControl(CacheControl.noStore())
                        .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                                .filename(row.getString("name"), StandardCharsets.UTF_8).build().toString())
                        .body(row.getBytes("content")))
                .optional().orElseThrow(ApiErrors::notFound);
    }

    void delete(UUID id) {
        if (id != null) {
            db.sql("delete from files where id = :id").param("id", id).update();
        }
    }
}
