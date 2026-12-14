package com.hirelens.apply.profile.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Configurable per-user job eligibility, location, and compensation policy.
 * Defaults contain only generic structural rules and never personal candidate PII.
 */
public class EligibilityPolicy {

    private List<String> targetRoles = new ArrayList<>();
    private List<String> excludedRoleKeywords = new ArrayList<>();
    private List<String> coreSkills = new ArrayList<>();
    private List<String> adjacentSkills = new ArrayList<>();
    private Integer targetGraduationYear;
    private double minExperienceYears = 0.0;
    private double maxExperienceYears = 1.0;
    private boolean allowExplicitFresherOverride = true;
    private boolean indiaRemoteEligible = true;
    private boolean willingToRelocateIndia = true;
    private List<String> preferredIndianCities = new ArrayList<>();
    private boolean allowInternationalRemoteOnlyWhenIndiaExplicit = true;
    private Double minTargetCompensationInrLpa;
    private boolean includeUndisclosedCompensationInReviewQueue = true;

    public EligibilityPolicy() {
    }

    public List<String> getTargetRoles() {
        return targetRoles;
    }

    public void setTargetRoles(List<String> targetRoles) {
        this.targetRoles = targetRoles == null ? new ArrayList<>() : new ArrayList<>(targetRoles);
    }

    public List<String> getExcludedRoleKeywords() {
        return excludedRoleKeywords;
    }

    public void setExcludedRoleKeywords(List<String> excludedRoleKeywords) {
        this.excludedRoleKeywords = excludedRoleKeywords == null ? new ArrayList<>() : new ArrayList<>(excludedRoleKeywords);
    }

    public List<String> getCoreSkills() {
        return coreSkills;
    }

    public void setCoreSkills(List<String> coreSkills) {
        this.coreSkills = coreSkills == null ? new ArrayList<>() : new ArrayList<>(coreSkills);
    }

    public List<String> getAdjacentSkills() {
        return adjacentSkills;
    }

    public void setAdjacentSkills(List<String> adjacentSkills) {
        this.adjacentSkills = adjacentSkills == null ? new ArrayList<>() : new ArrayList<>(adjacentSkills);
    }

    public Integer getTargetGraduationYear() {
        return targetGraduationYear;
    }

    public void setTargetGraduationYear(Integer targetGraduationYear) {
        this.targetGraduationYear = targetGraduationYear;
    }

    public double getMinExperienceYears() {
        return minExperienceYears;
    }

    public void setMinExperienceYears(double minExperienceYears) {
        this.minExperienceYears = minExperienceYears;
    }

    public double getMaxExperienceYears() {
        return maxExperienceYears;
    }

    public void setMaxExperienceYears(double maxExperienceYears) {
        this.maxExperienceYears = maxExperienceYears;
    }

    public boolean isAllowExplicitFresherOverride() {
        return allowExplicitFresherOverride;
    }

    public void setAllowExplicitFresherOverride(boolean allowExplicitFresherOverride) {
        this.allowExplicitFresherOverride = allowExplicitFresherOverride;
    }

    public boolean isIndiaRemoteEligible() {
        return indiaRemoteEligible;
    }

    public void setIndiaRemoteEligible(boolean indiaRemoteEligible) {
        this.indiaRemoteEligible = indiaRemoteEligible;
    }

    public boolean isWillingToRelocateIndia() {
        return willingToRelocateIndia;
    }

    public void setWillingToRelocateIndia(boolean willingToRelocateIndia) {
        this.willingToRelocateIndia = willingToRelocateIndia;
    }

    public List<String> getPreferredIndianCities() {
        return preferredIndianCities;
    }

    public void setPreferredIndianCities(List<String> preferredIndianCities) {
        this.preferredIndianCities = preferredIndianCities == null ? new ArrayList<>() : new ArrayList<>(preferredIndianCities);
    }

    public boolean isAllowInternationalRemoteOnlyWhenIndiaExplicit() {
        return allowInternationalRemoteOnlyWhenIndiaExplicit;
    }

    public void setAllowInternationalRemoteOnlyWhenIndiaExplicit(boolean allowInternationalRemoteOnlyWhenIndiaExplicit) {
        this.allowInternationalRemoteOnlyWhenIndiaExplicit = allowInternationalRemoteOnlyWhenIndiaExplicit;
    }

    public Double getMinTargetCompensationInrLpa() {
        return minTargetCompensationInrLpa;
    }

    public void setMinTargetCompensationInrLpa(Double minTargetCompensationInrLpa) {
        this.minTargetCompensationInrLpa = minTargetCompensationInrLpa;
    }

    public boolean isIncludeUndisclosedCompensationInReviewQueue() {
        return includeUndisclosedCompensationInReviewQueue;
    }

    public void setIncludeUndisclosedCompensationInReviewQueue(boolean includeUndisclosedCompensationInReviewQueue) {
        this.includeUndisclosedCompensationInReviewQueue = includeUndisclosedCompensationInReviewQueue;
    }
}
