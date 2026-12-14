package com.hirelens.auth.controller;

import com.hirelens.auth.dto.AuthConfigResponse;
import com.hirelens.auth.dto.AuthResponse;
import com.hirelens.auth.dto.AuthResponse.UserProfileResponse;
import com.hirelens.auth.dto.ExtensionTokenDtos.ExtensionSessionListResponse;
import com.hirelens.auth.dto.ExtensionTokenDtos.MintExtensionTokenRequest;
import com.hirelens.auth.dto.ExtensionTokenDtos.MintExtensionTokenResponse;
import com.hirelens.auth.dto.LoginRequest;
import com.hirelens.auth.dto.RegisterRequest;
import com.hirelens.auth.service.AuthService;
import com.hirelens.auth.service.ExtensionAuthService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final ExtensionAuthService extensionAuthService;

    public AuthController(AuthService authService, ExtensionAuthService extensionAuthService) {
        this.authService = authService;
        this.extensionAuthService = extensionAuthService;
    }

    @GetMapping("/config")
    public ResponseEntity<AuthConfigResponse> getConfig() {
        return ResponseEntity.ok(authService.getConfig());
    }

    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.register(request));
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok(authService.login(request));
    }

    @GetMapping("/me")
    public ResponseEntity<UserProfileResponse> me() {
        return ResponseEntity.ok(authService.getCurrentUser());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout() {
        authService.logoutCurrentToken();
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/extension-token")
    public ResponseEntity<MintExtensionTokenResponse> mintExtensionToken(
            @RequestBody(required = false) MintExtensionTokenRequest request) {
        String label = request != null ? request.label() : null;
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(extensionAuthService.mintExtensionToken(label));
    }

    @GetMapping("/extension-tokens")
    public ResponseEntity<ExtensionSessionListResponse> listExtensionTokens() {
        return ResponseEntity.ok(extensionAuthService.listExtensionTokens());
    }

    @DeleteMapping("/extension-token/{jti}")
    public ResponseEntity<Void> revokeExtensionToken(@PathVariable String jti) {
        extensionAuthService.revokeExtensionToken(jti);
        return ResponseEntity.noContent().build();
    }
}
