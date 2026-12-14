package com.hirelens.auth.context;

import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Production OwnerContext derived exclusively from the verified JWT subject in Spring Security's
 * SecurityContextHolder. Never reads owner identifiers from request headers or payloads.
 */
@Component
@ConditionalOnProperty(name = "hirelens.auth.enabled", havingValue = "true", matchIfMissing = true)
public class AuthenticatedOwnerContext implements OwnerContext {

    @Override
    public String getCurrentOwnerId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new HireLensException(ErrorCode.UNAUTHORIZED, "Authentication is required.");
        }
        Object principal = authentication.getPrincipal();
        if (principal instanceof Jwt jwt && StringUtils.hasText(jwt.getSubject())) {
            return jwt.getSubject();
        }
        String name = authentication.getName();
        if (StringUtils.hasText(name) && !"anonymousUser".equals(name)) {
            return name;
        }
        throw new HireLensException(ErrorCode.UNAUTHORIZED, "Valid authenticated subject is required.");
    }
}
