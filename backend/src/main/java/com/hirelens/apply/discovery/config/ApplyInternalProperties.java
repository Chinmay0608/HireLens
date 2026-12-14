package com.hirelens.apply.discovery.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "hirelens.apply.internal")
public class ApplyInternalProperties {

    private String ingestSecret = "";
    private long maxTimestampSkewSeconds = 300L;
    private int maxBatchJobs = 100;

    public String getIngestSecret() {
        return ingestSecret;
    }

    public void setIngestSecret(String ingestSecret) {
        this.ingestSecret = ingestSecret == null ? "" : ingestSecret;
    }

    public long getMaxTimestampSkewSeconds() {
        return maxTimestampSkewSeconds;
    }

    public void setMaxTimestampSkewSeconds(long maxTimestampSkewSeconds) {
        this.maxTimestampSkewSeconds = maxTimestampSkewSeconds;
    }

    public int getMaxBatchJobs() {
        return maxBatchJobs;
    }

    public void setMaxBatchJobs(int maxBatchJobs) {
        this.maxBatchJobs = maxBatchJobs;
    }
}
