package com.hirelens.fixer.model;

public record MissingSkillRecommendation(
        String skillName,
        String relatedJobRequirement,
        String recommendation,
        String candidateActionNote) {
}
