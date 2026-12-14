package com.hirelens.fixer.export;

import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import java.util.Locale;

/**
 * Resume Fixer export mode.
 * <ul>
 *   <li>{@link #PRESERVE_ORIGINAL_DESIGN} (DEFAULT): Keeps the original document's page geometry,
 *       typography, margins, alignment, rules, and hyperlinks intact, applying only explicitly
 *       approved edits that fit safely in-place and flagging unsafe edits for manual review.</li>
 *   <li>{@link #ATS_FRIENDLY_TEMPLATE} (OPTIONAL): Regenerates the document in a clean single-column
 *       ATS template; original visual layout is explicitly NOT preserved.</li>
 * </ul>
 */
public enum ExportMode {
    PRESERVE_ORIGINAL_DESIGN,
    ATS_FRIENDLY_TEMPLATE;

    public static ExportMode fromParam(String raw) {
        if (raw == null || raw.isBlank()) {
            return PRESERVE_ORIGINAL_DESIGN;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        if ("PRESERVE_ORIGINAL_DESIGN".equals(normalized) || "PRESERVE".equals(normalized) || "ORIGINAL".equals(normalized)) {
            return PRESERVE_ORIGINAL_DESIGN;
        }
        if ("ATS_FRIENDLY_TEMPLATE".equals(normalized) || "ATS_TEMPLATE".equals(normalized) || "TEMPLATE".equals(normalized)) {
            return ATS_FRIENDLY_TEMPLATE;
        }
        throw new HireLensException(
                ErrorCode.BAD_REQUEST,
                "Unsupported export mode '" + raw
                        + "'. Allowed values: PRESERVE_ORIGINAL_DESIGN, ATS_FRIENDLY_TEMPLATE.");
    }
}
