package com.hirelens.resume.parser;

import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class DocumentParserFactory {

    private final Map<SupportedDocumentType, DocumentParser> parsers = new EnumMap<>(SupportedDocumentType.class);

    public DocumentParserFactory(List<DocumentParser> parserBeans) {
        for (DocumentParser parser : parserBeans) {
            parsers.put(parser.supportedType(), parser);
        }
    }

    public DocumentParser getParser(SupportedDocumentType type) {
        DocumentParser parser = parsers.get(type);
        if (parser == null) {
            throw new HireLensException(
                    ErrorCode.UNSUPPORTED_MEDIA_TYPE,
                    "No document parser is registered for format: " + type);
        }
        return parser;
    }
}
