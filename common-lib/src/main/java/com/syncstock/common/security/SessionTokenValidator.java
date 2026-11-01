package com.syncstock.common.security;

import io.jsonwebtoken.Claims;

public interface SessionTokenValidator {
    boolean isActive(String token, Claims claims);
}
