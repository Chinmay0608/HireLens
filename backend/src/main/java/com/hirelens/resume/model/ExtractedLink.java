package com.hirelens.resume.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;

/**
 * Structured representation of a validated hyperlink discovered in a resume document
 * (from PDF link annotations, DOCX hyperlink relationships, or plain extracted text).
 */
@JsonInclude(Include.NON_NULL)
public record ExtractedLink(
        String url,
        String label,
        LinkSource source,
        Integer pageNumber,
        LinkRect rect) {

    public enum LinkSource {
        PDF_ANNOTATION,
        DOCX_HYPERLINK,
        PLAIN_TEXT
    }

    /**
     * Bounding rectangle in PDF user-space coordinates (lower-left origin, points).
     */
    public record LinkRect(double x, double y, double width, double height) {
    }
}
