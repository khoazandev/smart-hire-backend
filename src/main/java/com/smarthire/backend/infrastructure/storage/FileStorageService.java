package com.smarthire.backend.infrastructure.storage;

import com.smarthire.backend.core.exception.BadRequestException;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

@Service
@Slf4j
public class FileStorageService {

    public static final String MIME_JPEG = "image/jpeg";
    public static final String MIME_PNG = "image/png";
    public static final String MIME_WEBP = "image/webp";
    public static final String MIME_PDF = "application/pdf";
    public static final String MIME_DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    private static final Set<String> IMAGE_ALLOWLIST = Set.of(MIME_JPEG, MIME_PNG, MIME_WEBP);
    private static final Set<String> DOCUMENT_ALLOWLIST = Set.of(MIME_PDF, MIME_DOCX);

    private static final Map<String, String> MIME_TO_EXTENSION = Map.of(
            MIME_JPEG, ".jpg",
            MIME_PNG, ".png",
            MIME_WEBP, ".webp",
            MIME_PDF, ".pdf",
            MIME_DOCX, ".docx"
    );

    private static final int MAX_DOCX_ZIP_ENTRIES = 1_000;

    private final Path uploadDir;
    private final long maxFileSize;
    private final List<String> allowedImageTypes;
    private final List<String> allowedDocumentTypes;

    public FileStorageService(
            @Value("${app.storage.upload-dir}") String uploadDir,
            @Value("${app.storage.max-file-size}") long maxFileSize,
            @Value("${app.storage.allowed-image-types}") List<String> allowedImageTypes,
            @Value("${app.storage.allowed-document-types}") List<String> allowedDocumentTypes) {
        this.uploadDir = Paths.get(uploadDir).toAbsolutePath().normalize();
        this.maxFileSize = maxFileSize;
        this.allowedImageTypes = allowedImageTypes;
        this.allowedDocumentTypes = allowedDocumentTypes;
    }

    @PostConstruct
    public void init() {
        try {
            Files.createDirectories(uploadDir);
            log.info("Upload directory initialized: {}", uploadDir);
        } catch (IOException e) {
            throw new RuntimeException("Could not create upload directory: " + uploadDir, e);
        }
    }

    /**
     * Upload ảnh (avatar, logo, cover...).
     * Kiểm tra magic bytes và ép đuôi theo allowlist (jpg/png/webp).
     */
    public String storeImage(MultipartFile file, String subDir) {
        byte[] bytes = readAndCheckSize(file, "Image");
        String detectedMime = detectMimeFromMagicBytes(bytes);
        if (detectedMime == null
                || !IMAGE_ALLOWLIST.contains(detectedMime)
                || !allowedImageTypes.contains(detectedMime)) {
            throw new BadRequestException("Invalid image file content. Allowed formats: jpg, png, webp");
        }
        return storeValidatedBytes(bytes, detectedMime, subDir);
    }

    /**
     * Upload tài liệu (CV PDF/DOCX).
     * Kiểm tra magic bytes và ép đuôi theo allowlist (pdf/docx).
     */
    public String storeDocument(MultipartFile file, String subDir) {
        byte[] bytes = readAndCheckSize(file, "Document");
        String detectedMime = detectMimeFromMagicBytes(bytes);
        if (detectedMime == null
                || !DOCUMENT_ALLOWLIST.contains(detectedMime)
                || !allowedDocumentTypes.contains(detectedMime)) {
            throw new BadRequestException("Invalid document file content. Allowed formats: pdf, docx");
        }
        return storeValidatedBytes(bytes, detectedMime, subDir);
    }

    /**
     * Upload hồ sơ onboarding (chấp nhận ảnh jpg/png/webp hoặc tài liệu pdf/docx).
     */
    public String storeOnboardingFile(MultipartFile file, String subDir) {
        byte[] bytes = readAndCheckSize(file, "File");
        String detectedMime = detectMimeFromMagicBytes(bytes);
        boolean isAllowedImage = detectedMime != null
                && IMAGE_ALLOWLIST.contains(detectedMime)
                && allowedImageTypes.contains(detectedMime);
        boolean isAllowedDoc = detectedMime != null
                && DOCUMENT_ALLOWLIST.contains(detectedMime)
                && allowedDocumentTypes.contains(detectedMime);

        if (!isAllowedImage && !isAllowedDoc) {
            throw new BadRequestException(
                    "Invalid file content. Allowed: Image (jpg, png, webp) or Document (pdf, docx)");
        }
        return storeValidatedBytes(bytes, detectedMime, subDir);
    }

    /**
     * Xóa file theo đường dẫn relative.
     */
    public void deleteFile(String relativePath) {
        if (relativePath == null || relativePath.isBlank()
                || relativePath.startsWith("http://") || relativePath.startsWith("https://")) {
            return;
        }
        try {
            Path filePath = resolveSafePath(relativePath);
            Files.deleteIfExists(filePath);
            log.info("Deleted file: {}", filePath);
        } catch (IOException | BadRequestException e) {
            log.warn("Could not delete file: {}", relativePath, e);
        }
    }

    /**
     * Lấy absolute path từ relative path (có kiểm tra chống path traversal).
     */
    public Path getFilePath(String relativePath) {
        return resolveSafePath(relativePath);
    }

    private Path resolveSafePath(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            throw new BadRequestException("Invalid file path");
        }
        Path resolved = uploadDir.resolve(relativePath).normalize();
        if (!resolved.startsWith(uploadDir)) {
            throw new BadRequestException("Invalid file path");
        }
        return resolved;
    }

    private byte[] readAndCheckSize(MultipartFile file, String fileCategory) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException(fileCategory + " file is required");
        }
        if (file.getSize() > maxFileSize) {
            throw new BadRequestException(fileCategory + " file size must not exceed "
                    + (maxFileSize / 1024 / 1024) + "MB");
        }
        try {
            byte[] bytes = file.getBytes();
            if (bytes.length == 0) {
                throw new BadRequestException(fileCategory + " file is required");
            }
            if (bytes.length > maxFileSize) {
                throw new BadRequestException(fileCategory + " file size must not exceed "
                        + (maxFileSize / 1024 / 1024) + "MB");
            }
            return bytes;
        } catch (IOException e) {
            throw new RuntimeException("Failed to read uploaded file", e);
        }
    }

    /**
     * Detect canonical MIME type strictly from file magic bytes (ignores client Content-Type & filename).
     */
    public String detectMimeFromMagicBytes(byte[] bytes) {
        if (bytes == null || bytes.length < 4) {
            return null;
        }
        // JPEG: FF D8 FF
        if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return MIME_JPEG;
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (bytes.length >= 8
                && (bytes[0] & 0xFF) == 0x89
                && bytes[1] == 0x50 && bytes[2] == 0x4E && bytes[3] == 0x47
                && bytes[4] == 0x0D && bytes[5] == 0x0A && bytes[6] == 0x1A && bytes[7] == 0x0A) {
            return MIME_PNG;
        }
        // WebP: RIFF....WEBP
        if (bytes.length >= 12
                && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return MIME_WEBP;
        }
        // PDF: %PDF-
        if (bytes.length >= 5
                && bytes[0] == '%' && bytes[1] == 'P' && bytes[2] == 'D' && bytes[3] == 'F' && bytes[4] == '-') {
            return MIME_PDF;
        }
        // DOCX: ZIP header (PK\x03\x04) containing [Content_Types].xml and word/document.xml
        if (bytes[0] == 0x50 && bytes[1] == 0x4B && bytes[2] == 0x03 && bytes[3] == 0x04) {
            if (isValidDocxZip(bytes)) {
                return MIME_DOCX;
            }
        }
        return null;
    }

    private boolean isValidDocxZip(byte[] bytes) {
        boolean hasContentTypes = false;
        boolean hasWordDocument = false;
        int entryCount = 0;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (++entryCount > MAX_DOCX_ZIP_ENTRIES) {
                    return false;
                }
                String name = entry.getName();
                if ("[Content_Types].xml".equals(name)) {
                    hasContentTypes = true;
                } else if ("word/document.xml".equals(name)) {
                    hasWordDocument = true;
                }
                if (hasContentTypes && hasWordDocument) {
                    return true;
                }
            }
        } catch (IOException e) {
            return false;
        }
        return hasContentTypes && hasWordDocument;
    }

    private String storeValidatedBytes(byte[] bytes, String detectedMime, String subDir) {
        String ext = MIME_TO_EXTENSION.get(detectedMime);
        if (ext == null) {
            throw new BadRequestException("Unsupported file type");
        }
        try {
            Path targetDir = resolveSafePath(subDir);
            Files.createDirectories(targetDir);

            // Force canonical extension from allowlist; never preserve client-supplied extension
            String newFilename = UUID.randomUUID() + ext;
            Path targetPath = targetDir.resolve(newFilename).normalize();
            if (!targetPath.startsWith(targetDir)) {
                throw new BadRequestException("Invalid target file path");
            }
            Files.write(targetPath, bytes);

            String relativePath = subDir + "/" + newFilename;
            log.info("Stored file: {}", relativePath);
            return relativePath;
        } catch (IOException e) {
            throw new RuntimeException("Failed to store file", e);
        }
    }
}
