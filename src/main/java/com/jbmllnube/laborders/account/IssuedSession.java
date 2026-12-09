package com.jbmllnube.laborders.account;

import java.time.Instant;

/** The only moment the bearer token exists in clear: right after login. */
public record IssuedSession(String token, Instant expiresAt) {}
