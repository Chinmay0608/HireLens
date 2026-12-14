package com.hirelens.apply.events.controller;

import com.hirelens.apply.events.service.ApplyEventBroker;
import com.hirelens.common.context.OwnerContext;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Authenticated per-user SSE stream for HireLens Apply discovery, evaluation, digest, and draft
 * lifecycle updates. Strictly requires {@code ROLE_USER} (extension tokens are rejected with 403).
 */
@RestController
@RequestMapping("/api/v1/apply/events")
public class ApplyEventController {

    private final ApplyEventBroker eventBroker;
    private final OwnerContext ownerContext;

    public ApplyEventController(ApplyEventBroker eventBroker, OwnerContext ownerContext) {
        this.eventBroker = eventBroker;
        this.ownerContext = ownerContext;
    }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamEvents(
            @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId) {
        String ownerId = ownerContext.getCurrentOwnerId();
        return eventBroker.subscribe(ownerId, lastEventId);
    }
}
