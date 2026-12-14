package com.hirelens.resume.model;

import java.time.Instant;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document(collection = "resumes")
@CompoundIndexes({
    @CompoundIndex(name = "idx_resumes_owner_created", def = "{'ownerId': 1, 'createdAt': -1}"),
    @CompoundIndex(name = "idx_resumes_owner_hash", def = "{'ownerId': 1, 'contentHash': 1}")
})
public class Resume {

    @Id
    private String id;

    @Indexed
    private String ownerId;

    private String originalFileName;
    private String mimeType;
    private String documentType;
    private long fileSizeBytes;
    private String contentHash;
    private String extractedText;
    /**
     * Immutable original uploaded PDF/DOCX bytes (capped at 5 MB by upload validation).
     * Never mutated by Resume Fixer, excluded from summary list projections, never serialized
     * in JSON API responses, and hard-deleted whenever the Resume is deleted.
     */
    private byte[] originalFileBytes;
    private StructuralAtsReport structuralAtsReport;

    @CreatedDate
    private Instant createdAt;

    public Resume() {
    }

    public Resume(
            String ownerId,
            String originalFileName,
            String mimeType,
            String documentType,
            long fileSizeBytes,
            String contentHash,
            String extractedText,
            StructuralAtsReport structuralAtsReport) {
        this.ownerId = ownerId;
        this.originalFileName = originalFileName;
        this.mimeType = mimeType;
        this.documentType = documentType;
        this.fileSizeBytes = fileSizeBytes;
        this.contentHash = contentHash;
        this.extractedText = extractedText;
        this.structuralAtsReport = structuralAtsReport;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public void setOwnerId(String ownerId) {
        this.ownerId = ownerId;
    }

    public String getOriginalFileName() {
        return originalFileName;
    }

    public void setOriginalFileName(String originalFileName) {
        this.originalFileName = originalFileName;
    }

    public String getMimeType() {
        return mimeType;
    }

    public void setMimeType(String mimeType) {
        this.mimeType = mimeType;
    }

    public String getDocumentType() {
        return documentType;
    }

    public void setDocumentType(String documentType) {
        this.documentType = documentType;
    }

    public long getFileSizeBytes() {
        return fileSizeBytes;
    }

    public void setFileSizeBytes(long fileSizeBytes) {
        this.fileSizeBytes = fileSizeBytes;
    }

    public String getContentHash() {
        return contentHash;
    }

    public void setContentHash(String contentHash) {
        this.contentHash = contentHash;
    }

    public String getExtractedText() {
        return extractedText;
    }

    public void setExtractedText(String extractedText) {
        this.extractedText = extractedText;
    }

    public byte[] getOriginalFileBytes() {
        return originalFileBytes == null ? null : originalFileBytes.clone();
    }

    public void setOriginalFileBytes(byte[] originalFileBytes) {
        this.originalFileBytes = originalFileBytes == null ? null : originalFileBytes.clone();
    }

    public boolean hasOriginalFileBytes() {
        return originalFileBytes != null && originalFileBytes.length > 0;
    }

    public StructuralAtsReport getStructuralAtsReport() {
        return structuralAtsReport;
    }

    public void setStructuralAtsReport(StructuralAtsReport structuralAtsReport) {
        this.structuralAtsReport = structuralAtsReport;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
