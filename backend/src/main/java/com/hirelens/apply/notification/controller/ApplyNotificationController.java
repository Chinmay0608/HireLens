package com.hirelens.apply.notification.controller;

import com.hirelens.apply.notification.dto.ApplyNotificationDtos.ApplyNotificationListResponse;
import com.hirelens.apply.notification.dto.ApplyNotificationDtos.ApplyNotificationResponse;
import com.hirelens.apply.notification.dto.ApplyNotificationDtos.MarkAllReadResponse;
import com.hirelens.apply.notification.service.ApplyNotificationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/apply/notifications")
public class ApplyNotificationController {

    private final ApplyNotificationService notificationService;

    public ApplyNotificationController(ApplyNotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    public ResponseEntity<ApplyNotificationListResponse> listNotifications(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(notificationService.listNotifications(page, size));
    }

    @PostMapping("/{id}/read")
    public ResponseEntity<ApplyNotificationResponse> markRead(@PathVariable String id) {
        return ResponseEntity.ok(notificationService.markRead(id));
    }

    @PostMapping("/read-all")
    public ResponseEntity<MarkAllReadResponse> markAllRead() {
        return ResponseEntity.ok(notificationService.markAllRead());
    }
}
