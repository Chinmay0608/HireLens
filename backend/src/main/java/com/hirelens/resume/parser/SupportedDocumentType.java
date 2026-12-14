package com.hirelens.resume.parser;

public enum SupportedDocumentType {

    PDF("application/pdf"),
    DOCX("application/vnd.openxmlformats-officedocument.wordprocessingml.document");

    private final String canonicalMimeType;

    SupportedDocumentType(String canonicalMimeType) {
        this.canonicalMimeType = canonicalMimeType;
    }

    public String getCanonicalMimeType() {
        return canonicalMimeType;
    }
}
