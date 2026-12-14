package com.hirelens.common.util;

import java.util.regex.Pattern;

public final class TextSanitizer {

    private static final Pattern EXCESSIVE_BLANK_LINES = Pattern.compile("\\n{3,}");
    private static final Pattern TRAILING_SPACES = Pattern.compile("[ \\t]+\\n");
    private static final Pattern UNSAFE_CONTROL_CHARS = Pattern.compile("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]");
    private static final Pattern FILENAME_CONTROL_CHARS = Pattern.compile("[\\x00-\\x1F\\x7F\\r\\n\\t]+");

    private TextSanitizer() {
    }

    /**
     * Normalizes line endings, strips non-printable control characters, and collapses excessive blank lines
     * while preserving paragraph/section structure.
     */
    public static String normalizeExtractedText(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String cleaned = raw
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .replace('\u00A0', ' ');
        cleaned = UNSAFE_CONTROL_CHARS.matcher(cleaned).replaceAll("");
        cleaned = TRAILING_SPACES.matcher(cleaned).replaceAll("\n");
        cleaned = EXCESSIVE_BLANK_LINES.matcher(cleaned).replaceAll("\n\n");
        return cleaned.trim();
    }

    public static String sanitizeFilename(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            return "resume";
        }
        // Strip path separators to prevent path traversal in logs or metadata
        String baseName = originalFilename.replace('\\', '/');
        int slashIdx = baseName.lastIndexOf('/');
        if (slashIdx >= 0) {
            baseName = baseName.substring(slashIdx + 1);
        }
        baseName = FILENAME_CONTROL_CHARS.matcher(baseName).replaceAll(" ").trim();
        baseName = baseName.replaceAll("\\s{2,}", " ");
        if (baseName.isEmpty()) {
            return "resume";
        }
        return baseName.length() > 200 ? baseName.substring(0, 200) : baseName;
    }

    public static int countWords(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        String trimmed = text.trim();
        return trimmed.split("\\s+").length;
    }

    public static int countNonWhitespaceChars(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isWhitespace(text.charAt(i))) {
                count++;
            }
        }
        return count;
    }
}
