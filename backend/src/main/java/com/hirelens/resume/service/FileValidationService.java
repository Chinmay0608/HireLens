package com.hirelens.resume.service;

import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.util.TextSanitizer;
import com.hirelens.config.ResumeIngestionProperties;
import com.hirelens.resume.parser.SupportedDocumentType;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class FileValidationService {

    private static final byte[] PDF_MAGIC = {'%', 'P', 'D', 'F', '-'};
    private static final byte[] ZIP_MAGIC = {'P', 'K', 0x03, 0x04};
    private static final int ZIP_READ_BUFFER_SIZE = 8192;

    private final ResumeIngestionProperties properties;

    public FileValidationService(ResumeIngestionProperties properties) {
        this.properties = properties;
    }

    public ValidatedFile validate(MultipartFile multipartFile) {
        if (multipartFile == null || multipartFile.isEmpty()) {
            throw new HireLensException(
                    ErrorCode.BAD_REQUEST,
                    "Uploaded file is empty. Please provide a non-empty PDF or DOCX resume.");
        }

        if (multipartFile.getSize() > properties.getMaxFileSizeBytes()) {
            throw new HireLensException(
                    ErrorCode.PAYLOAD_TOO_LARGE,
                    "Uploaded file exceeds the maximum allowed size of "
                            + (properties.getMaxFileSizeBytes() / (1024 * 1024)) + " MB.");
        }

        byte[] bytes;
        try {
            bytes = multipartFile.getBytes();
        } catch (IOException ex) {
            throw new HireLensException(
                    ErrorCode.UNPROCESSABLE_DOCUMENT,
                    "Unable to read uploaded file bytes.",
                    ex);
        }

        if (bytes.length == 0) {
            throw new HireLensException(
                    ErrorCode.BAD_REQUEST,
                    "Uploaded file contains 0 bytes.");
        }

        if (bytes.length > properties.getMaxFileSizeBytes()) {
            throw new HireLensException(
                    ErrorCode.PAYLOAD_TOO_LARGE,
                    "Uploaded file exceeds the maximum allowed size of "
                            + (properties.getMaxFileSizeBytes() / (1024 * 1024)) + " MB.");
        }

        SupportedDocumentType detectedType = detectAndVerifySignature(bytes);
        String sanitizedName = TextSanitizer.sanitizeFilename(multipartFile.getOriginalFilename());

        return new ValidatedFile(
                detectedType,
                sanitizedName,
                detectedType.getCanonicalMimeType(),
                bytes.length,
                bytes);
    }

    public SupportedDocumentType detectAndVerifySignature(byte[] bytes) {
        if (startsWithPdfSignature(bytes)) {
            return SupportedDocumentType.PDF;
        }
        if (startsWith(bytes, ZIP_MAGIC)) {
            verifySafeDocxArchive(bytes);
            return SupportedDocumentType.DOCX;
        }
        throw new HireLensException(
                ErrorCode.UNSUPPORTED_MEDIA_TYPE,
                "Unsupported file signature. Only genuine PDF and DOCX files are accepted.");
    }

    private boolean startsWithPdfSignature(byte[] bytes) {
        int offset = 0;
        // Skip optional UTF-8 BOM if present before %PDF-
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xEF
                && (bytes[1] & 0xFF) == 0xBB
                && (bytes[2] & 0xFF) == 0xBF) {
            offset = 3;
        }
        if (bytes.length < offset + PDF_MAGIC.length) {
            return false;
        }
        for (int i = 0; i < PDF_MAGIC.length; i++) {
            if (bytes[offset + i] != PDF_MAGIC[i]) {
                return false;
            }
        }
        return true;
    }

    private boolean startsWith(byte[] bytes, byte[] prefix) {
        if (bytes.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (bytes[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    /**
     * Pre-scans ZIP archive structure with strict entry count and uncompressed byte limits to guard
     * against ZIP bombs and ensure the archive is genuinely a Word OOXML (.docx) package.
     */
    private void verifySafeDocxArchive(byte[] bytes) {
        boolean hasContentTypes = false;
        boolean hasWordDocument = false;
        boolean hasMacros = false;
        int entryCount = 0;
        long totalUncompressed = 0;
        byte[] buffer = new byte[ZIP_READ_BUFFER_SIZE];

        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entryCount++;
                if (entryCount > properties.getDocxMaxZipEntries()) {
                    throw new HireLensException(
                            ErrorCode.UNPROCESSABLE_DOCUMENT,
                            "DOCX archive exceeds maximum allowed entry count and was rejected for safety.");
                }

                String name = entry.getName();
                if (name.contains("..")) {
                    throw new HireLensException(
                            ErrorCode.UNPROCESSABLE_DOCUMENT,
                            "DOCX archive contains unsafe entry path.");
                }

                if ("[Content_Types].xml".equals(name)) {
                    hasContentTypes = true;
                } else if ("word/document.xml".equals(name)) {
                    hasWordDocument = true;
                } else if (name.toLowerCase().contains("vbaproject.bin")) {
                    hasMacros = true;
                }

                long entryUncompressed = 0;
                int read;
                while ((read = zis.read(buffer)) != -1) {
                    entryUncompressed += read;
                    totalUncompressed += read;
                    if (entryUncompressed > properties.getDocxMaxEntrySizeBytes()
                            || totalUncompressed > properties.getDocxMaxUncompressedBytes()) {
                        throw new HireLensException(
                                ErrorCode.UNPROCESSABLE_DOCUMENT,
                                "DOCX archive exceeds safe decompression limits and was rejected.");
                    }
                }
                zis.closeEntry();
            }
        } catch (HireLensException ex) {
            throw ex;
        } catch (IOException | IllegalArgumentException ex) {
            throw new HireLensException(
                    ErrorCode.UNPROCESSABLE_DOCUMENT,
                    "Malformed or corrupted DOCX archive.",
                    ex);
        }

        if (hasMacros) {
            throw new HireLensException(
                    ErrorCode.UNSUPPORTED_MEDIA_TYPE,
                    "Macro-enabled Word documents (.docm) are not accepted. Please upload a standard .docx file.");
        }

        if (!hasContentTypes || !hasWordDocument) {
            throw new HireLensException(
                    ErrorCode.UNSUPPORTED_MEDIA_TYPE,
                    "File is a ZIP archive but not a valid DOCX document (missing Word OOXML structure).");
        }
    }

    public record ValidatedFile(
            SupportedDocumentType documentType,
            String originalFileName,
            String canonicalMimeType,
            long fileSizeBytes,
            byte[] bytes) {
    }
}
