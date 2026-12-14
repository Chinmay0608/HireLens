package com.hirelens.common.context;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "hirelens.auth.enabled", havingValue = "false")
public class LocalSingleUserOwnerContext implements OwnerContext {

    private final String defaultLocalOwnerId;

    public LocalSingleUserOwnerContext(
            @Value("${hirelens.owner.default-local-id:local-default-user}") String defaultLocalOwnerId) {
        this.defaultLocalOwnerId = defaultLocalOwnerId;
    }

    @Override
    public String getCurrentOwnerId() {
        return defaultLocalOwnerId;
    }
}
