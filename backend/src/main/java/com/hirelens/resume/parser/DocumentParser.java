package com.hirelens.resume.parser;

public interface DocumentParser {

    SupportedDocumentType supportedType();

    ParsedDocument parse(byte[] fileBytes, String originalFileName);
}
