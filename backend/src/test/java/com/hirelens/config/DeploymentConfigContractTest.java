package com.hirelens.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class DeploymentConfigContractTest {

    private final Path repoRoot = Path.of("").toAbsolutePath().getParent();

    @Test
    void dockerComposeWiresStaleReaperAndHardenedLimitEnvironmentVariables() throws Exception {
        String compose = Files.readString(repoRoot.resolve("docker-compose.yml"));

        assertThat(compose)
                .contains("HIRELENS_STALE_REAPER_ENABLED:")
                .contains("HIRELENS_STALE_REAPER_SCHEDULING_ENABLED:")
                .contains("HIRELENS_STALE_REAPER_INTERVAL_MS:")
                .contains("HIRELENS_STALE_ANALYSIS_TIMEOUT_MINUTES:")
                .contains("HIRELENS_TRUSTED_PROXY_CIDRS:")
                .contains("HIRELENS_RL_FIXER_PREVIEW_CAPACITY:")
                .contains("HIRELENS_RL_FIXER_EXPORT_CAPACITY:")
                .contains("HIRELENS_RL_FIXER_MUTATE_CAPACITY:")
                .contains("HIRELENS_RL_HEALTH_CHECK_CAPACITY:")
                .contains("HIRELENS_MAX_SSE_PER_USER:")
                .contains("HIRELENS_MAX_SSE_PER_ANALYSIS:")
                .contains("HIRELENS_INTERNAL_INGEST_SECRET:");
    }

    @Test
    void nginxAppLocationsNeverExposesInternalIngestionEndpointsPublicly() throws Exception {
        String locations = Files.readString(repoRoot.resolve("frontend/nginx/snippets/app-locations.conf"));

        assertThat(locations)
                .contains("location ^~ /api/internal/")
                .contains("return 404;");
        assertThat(locations.indexOf("location ^~ /api/internal/"))
                .isLessThan(locations.indexOf("location /api/"));
    }

    @Test
    void httpsNginxTemplateRedirectsToCanonicalHostAndEntrypointRejectsWildcardServerName() throws Exception {
        String httpsTemplate = Files.readString(repoRoot.resolve("frontend/nginx/templates/https.conf"));
        String entrypoint = Files.readString(repoRoot.resolve("frontend/nginx/40-select-tls-config.sh"));

        assertThat(httpsTemplate)
                .contains("return 301 https://__CANONICAL_HOST__$request_uri;")
                .doesNotContain("https://$host$request_uri");

        assertThat(entrypoint)
                .contains("is_valid_hostname")
                .contains("CANONICAL_HOST")
                .contains("if [ \"$token\" = \"_\" ]")
                .contains("exit 1");
    }

    @Test
    void dockerComposeDefinesHardenedOptInApplyWorkerProfileAndPreservesReadOnlyBackend() throws Exception {
        String compose = Files.readString(repoRoot.resolve("docker-compose.yml"));
        String localCompose = Files.readString(repoRoot.resolve("docker-compose.local.yml"));

        assertThat(compose)
                .contains("read_only: true")
                .contains("apply-worker:")
                .contains("profiles: [\"apply-worker\"]")
                .contains("container_name: hirelens-apply-worker")
                .contains("no-new-privileges:true")
                .contains("mem_limit: 512m")
                .contains("gcc-job-radar export-hirelens")
                .contains("http://hirelens-backend:8080/api/internal/v1/apply/discovery/batches")
                .contains("HIRELENS_INTERNAL_INGEST_SECRET");

        assertThat(localCompose)
                .contains("apply-worker:")
                .contains("profiles: [\"apply-worker\"]")
                .contains("http://hirelens-backend:8080/api/internal/v1/apply/discovery/batches");
    }
}
