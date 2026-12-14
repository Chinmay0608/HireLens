package com.hirelens.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "hirelens.resume.ingestion")
public class ResumeIngestionProperties {

    private long maxFileSizeBytes = 5L * 1024 * 1024;
    private int maxPdfPages = 10;
    private int maxExtractedChars = 150_000;
    private int minExtractedChars = 20;
    private int scannedCharsPerPageThreshold = 80;
    private int nearlyEmptyPageCharThreshold = 35;
    private double docxMinInflateRatio = 0.01;
    private long docxMaxEntrySizeBytes = 10L * 1024 * 1024;
    private long docxMaxUncompressedBytes = 20L * 1024 * 1024;
    private int docxMaxZipEntries = 500;

    public long getMaxFileSizeBytes() {
        return maxFileSizeBytes;
    }

    public void setMaxFileSizeBytes(long maxFileSizeBytes) {
        this.maxFileSizeBytes = maxFileSizeBytes;
    }

    public int getMaxPdfPages() {
        return maxPdfPages;
    }

    public void setMaxPdfPages(int maxPdfPages) {
        this.maxPdfPages = maxPdfPages;
    }

    public int getMaxExtractedChars() {
        return maxExtractedChars;
    }

    public void setMaxExtractedChars(int maxExtractedChars) {
        this.maxExtractedChars = maxExtractedChars;
    }

    public int getMinExtractedChars() {
        return minExtractedChars;
    }

    public void setMinExtractedChars(int minExtractedChars) {
        this.minExtractedChars = minExtractedChars;
    }

    public int getScannedCharsPerPageThreshold() {
        return scannedCharsPerPageThreshold;
    }

    public void setScannedCharsPerPageThreshold(int scannedCharsPerPageThreshold) {
        this.scannedCharsPerPageThreshold = scannedCharsPerPageThreshold;
    }

    public int getNearlyEmptyPageCharThreshold() {
        return nearlyEmptyPageCharThreshold;
    }

    public void setNearlyEmptyPageCharThreshold(int nearlyEmptyPageCharThreshold) {
        this.nearlyEmptyPageCharThreshold = nearlyEmptyPageCharThreshold;
    }

    public double getDocxMinInflateRatio() {
        return docxMinInflateRatio;
    }

    public void setDocxMinInflateRatio(double docxMinInflateRatio) {
        this.docxMinInflateRatio = docxMinInflateRatio;
    }

    public long getDocxMaxEntrySizeBytes() {
        return docxMaxEntrySizeBytes;
    }

    public void setDocxMaxEntrySizeBytes(long docxMaxEntrySizeBytes) {
        this.docxMaxEntrySizeBytes = docxMaxEntrySizeBytes;
    }

    public long getDocxMaxUncompressedBytes() {
        return docxMaxUncompressedBytes;
    }

    public void setDocxMaxUncompressedBytes(long docxMaxUncompressedBytes) {
        this.docxMaxUncompressedBytes = docxMaxUncompressedBytes;
    }

    public int getDocxMaxZipEntries() {
        return docxMaxZipEntries;
    }

    public void setDocxMaxZipEntries(int docxMaxZipEntries) {
        this.docxMaxZipEntries = docxMaxZipEntries;
    }
}
