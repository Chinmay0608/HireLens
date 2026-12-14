package com.hirelens.common.context;

/**
 * Resolves the active resource owner identifier.
 * MVP runs in local single-user mode; pre-public hardening swaps in a JWT-backed implementation.
 */
public interface OwnerContext {

    String getCurrentOwnerId();
}
