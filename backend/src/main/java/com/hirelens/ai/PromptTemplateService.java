package com.hirelens.ai;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

@Service
public class PromptTemplateService {

    private static final String SHARED_GUARDRAILS_PATH = "prompts/common-untrusted-input-guardrails.st";
    private static final Pattern CONTROL_AND_NEWLINES = Pattern.compile("[\\r\\n\\t\\x00-\\x1F\\x7F]+");

    private final Map<String, String> templateCache = new ConcurrentHashMap<>();

    public String loadTemplate(String classpathLocation) {
        return templateCache.computeIfAbsent(classpathLocation, this::readClasspathResource);
    }

    public String loadSystemPromptWithGuardrails(String agentPromptClasspathLocation) {
        String guardrails = loadTemplate(SHARED_GUARDRAILS_PATH);
        String agentInstructions = loadTemplate(agentPromptClasspathLocation);
        return guardrails.trim() + "\n\n" + agentInstructions.trim();
    }

    public String render(String template, Map<String, String> variables) {
        String rendered = template;
        for (Map.Entry<String, String> entry : variables.entrySet()) {
            String placeholder = "{{" + entry.getKey() + "}}";
            String value = entry.getValue() == null ? "" : entry.getValue();
            rendered = rendered.replace(placeholder, value);
        }
        return rendered;
    }

    /**
     * Wraps user-supplied or model-derived untrusted text inside explicit delimiters,
     * case-insensitively neutralizes embedded opening/closing variants of the tag, and encodes
     * all remaining angle brackets so untrusted content cannot break out of its boundary or
     * spoof other trusted prompt sections.
     */
    public String wrapUntrustedData(String tagName, String rawContent, int maxChars) {
        String safe = rawContent == null ? "" : rawContent.trim();
        if (safe.length() > maxChars) {
            safe = safe.substring(0, maxChars).trim() + "\n[TRUNCATED_FOR_LENGTH_LIMIT]";
        }
        String quotedTag = Pattern.quote(tagName);
        Pattern closePattern = Pattern.compile("(?i)<\\s*/\\s*" + quotedTag + "\\s*>");
        Pattern openPattern = Pattern.compile("(?i)<\\s*" + quotedTag + "\\s*>");

        // 1. Neutralize case/whitespace variants of the enclosing delimiter
        safe = closePattern.matcher(safe).replaceAll("[/" + tagName + "]");
        safe = openPattern.matcher(safe).replaceAll("[" + tagName + "]");

        // 2. Encode all remaining angle brackets so cross-tags (e.g., </ROLE_CONTEXT>,
        //    <STRUCTURAL_ATS_CONTEXT>, malformed tags) cannot be interpreted as prompt delimiters.
        safe = escapeAngleBrackets(safe);

        return "<" + tagName + ">\n" + safe + "\n</" + tagName + ">";
    }

    /**
     * Sanitizes short trusted/semi-trusted scalar metadata values (such as seniority labels)
     * before placing them inside structural prompt blocks.
     */
    public String sanitizeSafeScalar(String value, int maxChars) {
        if (value == null) {
            return "";
        }
        String cleaned = CONTROL_AND_NEWLINES.matcher(value.trim()).replaceAll(" ");
        if (cleaned.length() > maxChars) {
            cleaned = cleaned.substring(0, maxChars).trim();
        }
        return escapeAngleBrackets(cleaned);
    }

    public String escapeAngleBrackets(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        return value.replace("<", "&lt;").replace(">", "&gt;");
    }

    private String readClasspathResource(String location) {
        ClassPathResource resource = new ClassPathResource(location);
        if (!resource.exists()) {
            throw new IllegalStateException("Prompt template not found on classpath: " + location);
        }
        try (InputStream is = resource.getInputStream()) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read prompt template: " + location, ex);
        }
    }
}
