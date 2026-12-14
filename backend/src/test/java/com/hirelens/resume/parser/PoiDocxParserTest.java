package com.hirelens.resume.parser;

import static org.assertj.core.api.Assertions.assertThat;

import com.hirelens.config.ResumeIngestionProperties;
import com.hirelens.resume.TestDocumentFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PoiDocxParserTest {

    private PoiDocxParser parser;

    @BeforeEach
    void setUp() {
        parser = new PoiDocxParser(new ResumeIngestionProperties());
    }

    @Test
    void extractsParagraphsAndTablesWithoutDuplication() throws Exception {
        byte[] docx = TestDocumentFixtures.createSampleResumeDocxWithTable();

        ParsedDocument parsed = parser.parse(docx, "resume.docx");

        assertThat(parsed.documentType()).isEqualTo(SupportedDocumentType.DOCX);
        assertThat(parsed.tableCount()).isEqualTo(1);
        assertThat(parsed.extractedText())
                .contains("Alex Mercer")
                .contains("Work Experience")
                .contains("Cloud Architecture Practitioner | 2024");

        // Ensure table cell text appears only once (no duplicate extraction)
        String text = parsed.extractedText();
        int first = text.indexOf("Cloud Architecture Practitioner");
        int last = text.lastIndexOf("Cloud Architecture Practitioner");
        assertThat(first).isGreaterThan(-1).isEqualTo(last);
    }

    @Test
    void detectsHeaderContactTextAndEmitsWarning() throws Exception {
        byte[] docx = TestDocumentFixtures.createDocxWithHeaderContact();

        ParsedDocument parsed = parser.parse(docx, "header-contact.docx");

        assertThat(parsed.headerFooterTextDetected()).isTrue();
        assertThat(parsed.extractedText()).contains("header.only.contact@example.com");
        assertThat(parsed.extractionWarnings())
                .anySatisfy(w -> assertThat(w).containsIgnoringCase("header or footer"));
    }

    @Test
    void extractsEmptyStringFromBlankDocx() throws Exception {
        byte[] emptyDocx = TestDocumentFixtures.createEmptyDocx();

        ParsedDocument parsed = parser.parse(emptyDocx, "empty.docx");

        assertThat(parsed.extractedText()).isBlank();
    }
}
