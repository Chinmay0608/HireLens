package com.hirelens.auth.dto;

public record AuthConfigResponse(
        boolean authEnabled,
        String mode) {
}
