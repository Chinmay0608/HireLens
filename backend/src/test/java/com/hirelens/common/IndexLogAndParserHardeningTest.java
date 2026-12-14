package com.hirelens.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.filter.CorrelationIdFilter;
import com.hirelens.common.util.TextSanitizer;
import com.hirelens.config.MongoIndexInitializer;
import com.hirelens.config.ResumeIngestionProperties;
import com.hirelens.resume.parser.PoiDocxParser;
import java.io.ByteArrayOutputStream;
import java.util.UUID;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class IndexLogAndParserHardeningTest {

    @Test
    void mongoIndexInitializerFailsFastInProdOnIndexErrorAndWarnsInDev() {
        MongoTemplate mongoTemplate = mock(MongoTemplate.class);
        IndexOperations failingOps = mock(IndexOperations.class);
        when(mongoTemplate.indexOps(any(Class.class))).thenReturn(failingOps);
        when(failingOps.createIndex(any())).thenThrow(
                new RuntimeException("Simulated Atlas failure with mongodb+srv://secret:pass@cluster"));

        MongoIndexInitializer prodInitializer = new MongoIndexInitializer(mongoTemplate, true, true);
        assertThatThrownBy(prodInitializer::ensureIndexes)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Required MongoDB index initialization failed")
                .hasMessageNotContaining("secret:pass");

        // Non-prod mode degrades gracefully without crashing startup
        MongoIndexInitializer devInitializer = new MongoIndexInitializer(mongoTemplate, true, false);
        assertThatCode(devInitializer::ensureIndexes).doesNotThrowAnyException();

        // Missing URI in prod fail-fast mode throws
        MongoIndexInitializer prodMissingUri = new MongoIndexInitializer(mongoTemplate, false, true);
        assertThatThrownBy(prodMissingUri::ensureIndexes)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not configured");
    }

    @Test
    void correlationIdFilterRejectsLogInjectionHeadersAndSanitizesFilenamesAgainstCrlfAndTab() throws Exception {
        CorrelationIdFilter filter = new CorrelationIdFilter();

        // 1. Valid correlation ID is preserved
        MockHttpServletRequest validReq = new MockHttpServletRequest("GET", "/api/v1/health");
        validReq.addHeader("X-Correlation-Id", "req-2026.abc_123");
        MockHttpServletResponse validRes = new MockHttpServletResponse();
        filter.doFilter(validReq, validRes, new MockFilterChain());
        assertThat(validRes.getHeader("X-Correlation-Id")).isEqualTo("req-2026.abc_123");

        // 2. Malicious CRLF / log-injection / overly long header is replaced with a UUID
        for (String malicious : new String[] {
            "id-1\r\nFAKE_LOG user=admin",
            "id with spaces",
            "x".repeat(65),
            "<script>alert(1)</script>"
        }) {
            MockHttpServletRequest badReq = new MockHttpServletRequest("GET", "/api/v1/health");
            badReq.addHeader("X-Correlation-Id", malicious);
            MockHttpServletResponse badRes = new MockHttpServletResponse();
            filter.doFilter(badReq, badRes, new MockFilterChain());
            String assigned = badRes.getHeader("X-Correlation-Id");
            assertThat(assigned).isNotEqualTo(malicious);
            assertThatCode(() -> UUID.fromString(assigned)).doesNotThrowAnyException();
        }

        // 3. Filename sanitization strips CR, LF, TAB, and path separators
        String dirty = "../../evil\r\nFAKE\tLOG_resume.pdf";
        String cleaned = TextSanitizer.sanitizeFilename(dirty);
        assertThat(cleaned)
                .doesNotContain("\r")
                .doesNotContain("\n")
                .doesNotContain("\t")
                .doesNotContain("/")
                .doesNotContain("\\")
                .endsWith(".pdf");
    }

    @Test
    void poiDocxParserRejectsDeeplyNestedTablesAndOversizedIncrementalText() throws Exception {
        ResumeIngestionProperties props = new ResumeIngestionProperties();
        props.setMaxExtractedChars(500);
        PoiDocxParser parser = new PoiDocxParser(props);

        // 1. Build DOCX with 10 nested tables (> MAX_TABLE_NESTING_DEPTH = 8)
        byte[] nestedDocx;
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XWPFTable currentTable = doc.createTable(1, 1);
            for (int depth = 0; depth < 10; depth++) {
                XWPFTableCell cell = currentTable.getRow(0).getCell(0);
                currentTable = new XWPFTable(cell.getCTTc().addNewTbl(), cell);
                if (currentTable.getNumberOfRows() == 0) {
                    currentTable.createRow();
                }
                if (currentTable.getRow(0).getTableCells().isEmpty()) {
                    currentTable.getRow(0).createCell();
                }
            }
            doc.write(out);
            nestedDocx = out.toByteArray();
        }

        assertThatThrownBy(() -> parser.parse(nestedDocx, "nested.docx"))
                .isInstanceOf(HireLensException.class)
                .satisfies(ex -> assertThat(((HireLensException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.UNPROCESSABLE_DOCUMENT))
                .hasMessageContaining("table nesting");

        // 2. Incremental extracted character limit trips during paragraph scan
        byte[] largeDocx;
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (int i = 0; i < 20; i++) {
                XWPFParagraph p = doc.createParagraph();
                p.createRun().setText("Java backend engineering bullet text ".repeat(5));
            }
            doc.write(out);
            largeDocx = out.toByteArray();
        }

        assertThatThrownBy(() -> parser.parse(largeDocx, "large.docx"))
                .isInstanceOf(HireLensException.class)
                .satisfies(ex -> assertThat(((HireLensException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.UNPROCESSABLE_DOCUMENT))
                .hasMessageContaining("maximum allowed limit");
    }
}
