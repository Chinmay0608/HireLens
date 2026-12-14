package com.hirelens.analysis.model;

public enum AnalysisStatus {
    PENDING,
    PROCESSING,
    COMPLETED,
    PROVISIONAL,
    FAILED;

    public boolean isTerminal() {
        return this == COMPLETED || this == PROVISIONAL || this == FAILED;
    }
}
