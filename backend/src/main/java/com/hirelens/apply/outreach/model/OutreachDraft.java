package com.hirelens.apply.outreach.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Saved cold-application or referral-request email draft grounded in the candidate's verified
 * profile and resume evidence.
 */
@Document(collection = "outreach_drafts")
@CompoundIndexes({
    @CompoundIndex(name = "idx_outreach_drafts_owner_updated", def = "{'ownerId': 1, 'updatedAt': -1}"),
    @CompoundIndex(name = "idx_outreach_drafts_owner_status_updated", def = "{'ownerId': 1, 'status': 1, 'updatedAt': -1}")
})
public class OutreachDraft {

    @Id
    private String id;

    private String ownerId;
    private OutreachType outreachType = OutreachType.COLD_EMAIL;
    private OutreachStatus status = OutreachStatus.DRAFT;

    private String company;
    private String roleTitle;
    private String recipientName;
    private String recipientEmail;
    private String contactSource;
    private String contactSearchUrl;

    private String sourceJobId;
    private String sourcePostUrl;
    private String sourcePostSnippet;

    private String resumeId;
    private String resumeFilename;

    private String subject;
    private String body;
    private List<String> groundingHighlights = new ArrayList<>();
    private String generationMode;

    private Instant sentAt;
    private Instant repliedAt;
    private Instant createdAt;
    private Instant updatedAt;

    public OutreachDraft() {
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public void setOwnerId(String ownerId) {
        this.ownerId = ownerId;
    }

    public OutreachType getOutreachType() {
        return outreachType;
    }

    public void setOutreachType(OutreachType outreachType) {
        this.outreachType = outreachType;
    }

    public OutreachStatus getStatus() {
        return status;
    }

    public void setStatus(OutreachStatus status) {
        this.status = status;
    }

    public String getCompany() {
        return company;
    }

    public void setCompany(String company) {
        this.company = company;
    }

    public String getRoleTitle() {
        return roleTitle;
    }

    public void setRoleTitle(String roleTitle) {
        this.roleTitle = roleTitle;
    }

    public String getRecipientName() {
        return recipientName;
    }

    public void setRecipientName(String recipientName) {
        this.recipientName = recipientName;
    }

    public String getRecipientEmail() {
        return recipientEmail;
    }

    public void setRecipientEmail(String recipientEmail) {
        this.recipientEmail = recipientEmail;
    }

    public String getContactSource() {
        return contactSource;
    }

    public void setContactSource(String contactSource) {
        this.contactSource = contactSource;
    }

    public String getContactSearchUrl() {
        return contactSearchUrl;
    }

    public void setContactSearchUrl(String contactSearchUrl) {
        this.contactSearchUrl = contactSearchUrl;
    }

    public String getSourceJobId() {
        return sourceJobId;
    }

    public void setSourceJobId(String sourceJobId) {
        this.sourceJobId = sourceJobId;
    }

    public String getSourcePostUrl() {
        return sourcePostUrl;
    }

    public void setSourcePostUrl(String sourcePostUrl) {
        this.sourcePostUrl = sourcePostUrl;
    }

    public String getSourcePostSnippet() {
        return sourcePostSnippet;
    }

    public void setSourcePostSnippet(String sourcePostSnippet) {
        this.sourcePostSnippet = sourcePostSnippet;
    }

    public String getResumeId() {
        return resumeId;
    }

    public void setResumeId(String resumeId) {
        this.resumeId = resumeId;
    }

    public String getResumeFilename() {
        return resumeFilename;
    }

    public void setResumeFilename(String resumeFilename) {
        this.resumeFilename = resumeFilename;
    }

    public String getSubject() {
        return subject;
    }

    public void setSubject(String subject) {
        this.subject = subject;
    }

    public String getBody() {
        return body;
    }

    public void setBody(String body) {
        this.body = body;
    }

    public List<String> getGroundingHighlights() {
        return groundingHighlights;
    }

    public void setGroundingHighlights(List<String> groundingHighlights) {
        this.groundingHighlights = groundingHighlights != null ? new ArrayList<>(groundingHighlights) : new ArrayList<>();
    }

    public String getGenerationMode() {
        return generationMode;
    }

    public void setGenerationMode(String generationMode) {
        this.generationMode = generationMode;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public void setSentAt(Instant sentAt) {
        this.sentAt = sentAt;
    }

    public Instant getRepliedAt() {
        return repliedAt;
    }

    public void setRepliedAt(Instant repliedAt) {
        this.repliedAt = repliedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
