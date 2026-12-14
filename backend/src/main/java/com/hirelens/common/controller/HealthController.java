package com.hirelens.common.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import java.time.Instant;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/health")
public class HealthController {

    private static final Logger log = LoggerFactory.getLogger(HealthController.class);

    private final MongoTemplate mongoTemplate;
    private final String applicationName;
    private final boolean mongoUriConfigured;
    private final boolean virtualThreadsEnabled;
    private final boolean exposeDetails;
    private final boolean requireDatabase;

    public HealthController(
            MongoTemplate mongoTemplate,
            @Value("${spring.application.name:hirelens-backend}") String applicationName,
            @Value("${hirelens.mongo.uri-configured:}") String mongoUri,
            @Value("${spring.threads.virtual.enabled:false}") boolean virtualThreadsEnabled,
            @Value("${hirelens.health.expose-details:true}") boolean exposeDetails,
            @Value("${hirelens.health.require-database:false}") boolean requireDatabase) {
        this.mongoTemplate = mongoTemplate;
        this.applicationName = applicationName;
        this.mongoUriConfigured = StringUtils.hasText(mongoUri);
        this.virtualThreadsEnabled = virtualThreadsEnabled;
        this.exposeDetails = exposeDetails;
        this.requireDatabase = requireDatabase;
    }

    @GetMapping
    public ResponseEntity<HealthResponse> getHealth() {
        DatabaseHealth dbHealth = checkDatabase();
        boolean ready = isDatabaseReady(dbHealth);
        HttpStatus httpStatus = ready ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE;

        HealthResponse response = new HealthResponse(
                ready ? "UP" : "DOWN",
                applicationName,
                exposeDetails ? "0.1.0-SNAPSHOT" : null,
                exposeDetails ? System.getProperty("java.version") : null,
                exposeDetails ? virtualThreadsEnabled : null,
                exposeDetails ? Thread.currentThread().isVirtual() : null,
                exposeDetails ? dbHealth : new DatabaseHealth(dbHealth.configured(), dbHealth.status(), null),
                Instant.now().toString());
        return ResponseEntity.status(httpStatus).body(response);
    }

    @GetMapping("/live")
    public ResponseEntity<ProbeResponse> getLiveness() {
        return ResponseEntity.ok(new ProbeResponse("UP", applicationName, Instant.now().toString()));
    }

    @GetMapping("/ready")
    public ResponseEntity<ReadinessResponse> getReadiness() {
        DatabaseHealth dbHealth = checkDatabase();
        boolean ready = isDatabaseReady(dbHealth);
        HttpStatus httpStatus = ready ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE;
        return ResponseEntity.status(httpStatus).body(new ReadinessResponse(
                ready ? "UP" : "DOWN",
                applicationName,
                dbHealth.status(),
                Instant.now().toString()));
    }

    private boolean isDatabaseReady(DatabaseHealth dbHealth) {
        if ("UP".equals(dbHealth.status())) {
            return true;
        }
        if ("NOT_CONFIGURED".equals(dbHealth.status()) && !requireDatabase) {
            return true;
        }
        return false;
    }

    private DatabaseHealth checkDatabase() {
        if (!mongoUriConfigured) {
            return new DatabaseHealth(
                    false,
                    "NOT_CONFIGURED",
                    requireDatabase
                            ? "Database connection is not configured."
                            : "Set MONGODB_URI environment variable to verify MongoDB Atlas connectivity.");
        }
        try {
            Document result = mongoTemplate.executeCommand(new Document("ping", 1));
            Number ok = result != null ? result.get("ok", Number.class) : null;
            if (ok != null && ok.intValue() == 1) {
                return new DatabaseHealth(true, "UP", "MongoDB ping succeeded.");
            }
            return new DatabaseHealth(true, "DEGRADED", "MongoDB ping returned unexpected response.");
        } catch (Exception ex) {
            log.warn("MongoDB health ping failed: {}", ex.getMessage());
            return new DatabaseHealth(true, "DOWN", "Unable to reach configured MongoDB instance.");
        }
    }

    @JsonInclude(Include.NON_NULL)
    public record HealthResponse(
            String status,
            String service,
            String version,
            String javaVersion,
            Boolean virtualThreadsEnabled,
            Boolean handledOnVirtualThread,
            DatabaseHealth database,
            String timestamp) {
    }

    @JsonInclude(Include.NON_NULL)
    public record DatabaseHealth(
            boolean configured,
            String status,
            String detail) {
    }

    public record ProbeResponse(
            String status,
            String service,
            String timestamp) {
    }

    public record ReadinessResponse(
            String status,
            String service,
            String databaseStatus,
            String timestamp) {
    }
}
