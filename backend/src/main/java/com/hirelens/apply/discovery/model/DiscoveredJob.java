package com.hirelens.apply.discovery.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Deduplicated global job posting ingested from GCC Job Radar (or future discovery sources).
 * Per-user eligibility, 5-state salary classification, and fit scoring live in Phase 3.
 */
@Document(collection = "discovered_jobs")
@CompoundIndexes({
    @CompoundIndex(name = "idx_discovered_jobs_active_ingested", def = "{'isActive': 1, 'ingestedAt': -1}")
})
public class DiscoveredJob {

    @Id
    private String id;

    @Indexed(unique = true)
    private String canonicalJobFingerprint;

    private String externalId;
    private String provider;
    private String boardToken;
    private String company;
    private String companyLower;
    private String title;
    private List<String> locations = new ArrayList<>();
    private String locationRaw;
    private String workplaceType;
    private boolean isRemoteClaimed;
    private String canonicalApplyUrl;
    private String rawApplyUrl;
    private String publishedAt;
    private String applicationDeadline;
    private String descriptionText;
    private String descriptionFetchStatus;
    private List<String> compensationRawSnippets = new ArrayList<>();
    private Map<String, Object> sourceMetadata = new LinkedHashMap<>();

    private boolean isActive = true;
    private Instant firstSeenAt;
    private Instant lastSeenAt;
    private Instant ingestedAt;
    private String lastBatchId;
    private String discoveredVia;

    public DiscoveredJob() {
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getCanonicalJobFingerprint() {
        return canonicalJobFingerprint;
    }

    public void setCanonicalJobFingerprint(String canonicalJobFingerprint) {
        this.canonicalJobFingerprint = canonicalJobFingerprint;
    }

    public String getExternalId() {
        return externalId;
    }

    public void setExternalId(String externalId) {
        this.externalId = externalId;
    }

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getBoardToken() {
        return boardToken;
    }

    public void setBoardToken(String boardToken) {
        this.boardToken = boardToken;
    }

    public String getCompany() {
        return company;
    }

    public void setCompany(String company) {
        this.company = company;
    }

    public String getCompanyLower() {
        return companyLower;
    }

    public void setCompanyLower(String companyLower) {
        this.companyLower = companyLower;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public List<String> getLocations() {
        return locations;
    }

    public void setLocations(List<String> locations) {
        this.locations = locations == null ? new ArrayList<>() : new ArrayList<>(locations);
    }

    public String getLocationRaw() {
        return locationRaw;
    }

    public void setLocationRaw(String locationRaw) {
        this.locationRaw = locationRaw;
    }

    public String getWorkplaceType() {
        return workplaceType;
    }

    public void setWorkplaceType(String workplaceType) {
        this.workplaceType = workplaceType;
    }

    public boolean isRemoteClaimed() {
        return isRemoteClaimed;
    }

    public void setRemoteClaimed(boolean remoteClaimed) {
        isRemoteClaimed = remoteClaimed;
    }

    public String getCanonicalApplyUrl() {
        return canonicalApplyUrl;
    }

    public void setCanonicalApplyUrl(String canonicalApplyUrl) {
        this.canonicalApplyUrl = canonicalApplyUrl;
    }

    public String getRawApplyUrl() {
        return rawApplyUrl;
    }

    public void setRawApplyUrl(String rawApplyUrl) {
        this.rawApplyUrl = rawApplyUrl;
    }

    public String getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(String publishedAt) {
        this.publishedAt = publishedAt;
    }

    public String getApplicationDeadline() {
        return applicationDeadline;
    }

    public void setApplicationDeadline(String applicationDeadline) {
        this.applicationDeadline = applicationDeadline;
    }

    public String getDescriptionText() {
        return descriptionText;
    }

    public void setDescriptionText(String descriptionText) {
        this.descriptionText = descriptionText;
    }

    public String getDescriptionFetchStatus() {
        return descriptionFetchStatus;
    }

    public void setDescriptionFetchStatus(String descriptionFetchStatus) {
        this.descriptionFetchStatus = descriptionFetchStatus;
    }

    public List<String> getCompensationRawSnippets() {
        return compensationRawSnippets;
    }

    public void setCompensationRawSnippets(List<String> compensationRawSnippets) {
        this.compensationRawSnippets = compensationRawSnippets == null
                ? new ArrayList<>()
                : new ArrayList<>(compensationRawSnippets);
    }

    public Map<String, Object> getSourceMetadata() {
        return sourceMetadata;
    }

    public void setSourceMetadata(Map<String, Object> sourceMetadata) {
        this.sourceMetadata = sourceMetadata == null
                ? new LinkedHashMap<>()
                : new LinkedHashMap<>(sourceMetadata);
    }

    public boolean isActive() {
        return isActive;
    }

    public void setActive(boolean active) {
        isActive = active;
    }

    public Instant getFirstSeenAt() {
        return firstSeenAt;
    }

    public void setFirstSeenAt(Instant firstSeenAt) {
        this.firstSeenAt = firstSeenAt;
    }

    public Instant getLastSeenAt() {
        return lastSeenAt;
    }

    public void setLastSeenAt(Instant lastSeenAt) {
        this.lastSeenAt = lastSeenAt;
    }

    public Instant getIngestedAt() {
        return ingestedAt;
    }

    public void setIngestedAt(Instant ingestedAt) {
        this.ingestedAt = ingestedAt;
    }

    public String getLastBatchId() {
        return lastBatchId;
    }

    public void setLastBatchId(String lastBatchId) {
        this.lastBatchId = lastBatchId;
    }

    public String getDiscoveredVia() {
        return discoveredVia;
    }

    public void setDiscoveredVia(String discoveredVia) {
        this.discoveredVia = discoveredVia;
    }
}
