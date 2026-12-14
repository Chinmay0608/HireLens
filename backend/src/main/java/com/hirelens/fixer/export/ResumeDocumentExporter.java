package com.hirelens.fixer.export;

import com.hirelens.fixer.service.ResumePreviewAssembler.ResumePreviewResult;

public interface ResumeDocumentExporter {

    byte[] export(ResumePreviewResult preview);

    String contentType();

    String fileExtension();
}
