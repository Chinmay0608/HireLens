package com.hirelens.config;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "hirelens.resume.ats")
public class StructuralAtsProperties {

    private Weights weights = new Weights();
    private String defaultSeniorityProfile = "MID_LEVEL";
    private Map<String, LengthProfile> profiles = defaultProfiles();

    public Weights getWeights() {
        return weights;
    }

    public void setWeights(Weights weights) {
        this.weights = weights;
    }

    public String getDefaultSeniorityProfile() {
        return defaultSeniorityProfile;
    }

    public void setDefaultSeniorityProfile(String defaultSeniorityProfile) {
        this.defaultSeniorityProfile = defaultSeniorityProfile;
    }

    public Map<String, LengthProfile> getProfiles() {
        return profiles;
    }

    public void setProfiles(Map<String, LengthProfile> profiles) {
        this.profiles = profiles;
    }

    public LengthProfile resolveProfile(String requestedProfile) {
        String key = (requestedProfile == null || requestedProfile.isBlank())
                ? defaultSeniorityProfile
                : requestedProfile.trim().toUpperCase();
        LengthProfile found = profiles.get(key);
        if (found != null) {
            return found;
        }
        return profiles.getOrDefault(defaultSeniorityProfile, defaultProfiles().get("MID_LEVEL"));
    }

    public String resolveProfileKey(String requestedProfile) {
        String key = (requestedProfile == null || requestedProfile.isBlank())
                ? defaultSeniorityProfile
                : requestedProfile.trim().toUpperCase();
        return profiles.containsKey(key) ? key : defaultSeniorityProfile;
    }

    private static Map<String, LengthProfile> defaultProfiles() {
        Map<String, LengthProfile> map = new LinkedHashMap<>();
        map.put("ENTRY_LEVEL", new LengthProfile(1, 2, 200, 900, true));
        map.put("MID_LEVEL", new LengthProfile(1, 2, 280, 1400, false));
        map.put("SENIOR", new LengthProfile(1, 3, 380, 2200, false));
        map.put("LEADERSHIP", new LengthProfile(2, 4, 450, 2800, false));
        map.put("ACADEMIC_CV", new LengthProfile(1, 10, 400, 8000, true));
        return map;
    }

    public static class Weights {
        private int extractableTextQuality = 25;
        private int essentialSectionCoverage = 25;
        private int contactPresence = 15;
        private int lengthAndDensity = 20;
        private int formattingCleanliness = 15;

        public int getExtractableTextQuality() {
            return extractableTextQuality;
        }

        public void setExtractableTextQuality(int extractableTextQuality) {
            this.extractableTextQuality = extractableTextQuality;
        }

        public int getEssentialSectionCoverage() {
            return essentialSectionCoverage;
        }

        public void setEssentialSectionCoverage(int essentialSectionCoverage) {
            this.essentialSectionCoverage = essentialSectionCoverage;
        }

        public int getContactPresence() {
            return contactPresence;
        }

        public void setContactPresence(int contactPresence) {
            this.contactPresence = contactPresence;
        }

        public int getLengthAndDensity() {
            return lengthAndDensity;
        }

        public void setLengthAndDensity(int lengthAndDensity) {
            this.lengthAndDensity = lengthAndDensity;
        }

        public int getFormattingCleanliness() {
            return formattingCleanliness;
        }

        public void setFormattingCleanliness(int formattingCleanliness) {
            this.formattingCleanliness = formattingCleanliness;
        }
    }

    public static class LengthProfile {
        private int minPages;
        private int maxPages;
        private int minWords;
        private int maxWords;
        private boolean allowProjectsAsExperience;

        public LengthProfile() {
        }

        public LengthProfile(
                int minPages,
                int maxPages,
                int minWords,
                int maxWords,
                boolean allowProjectsAsExperience) {
            this.minPages = minPages;
            this.maxPages = maxPages;
            this.minWords = minWords;
            this.maxWords = maxWords;
            this.allowProjectsAsExperience = allowProjectsAsExperience;
        }

        public int getMinPages() {
            return minPages;
        }

        public void setMinPages(int minPages) {
            this.minPages = minPages;
        }

        public int getMaxPages() {
            return maxPages;
        }

        public void setMaxPages(int maxPages) {
            this.maxPages = maxPages;
        }

        public int getMinWords() {
            return minWords;
        }

        public void setMinWords(int minWords) {
            this.minWords = minWords;
        }

        public int getMaxWords() {
            return maxWords;
        }

        public void setMaxWords(int maxWords) {
            this.maxWords = maxWords;
        }

        public boolean isAllowProjectsAsExperience() {
            return allowProjectsAsExperience;
        }

        public void setAllowProjectsAsExperience(boolean allowProjectsAsExperience) {
            this.allowProjectsAsExperience = allowProjectsAsExperience;
        }
    }
}
