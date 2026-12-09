package com.jbmllnube.laborders.account;

import java.time.Instant;
import java.util.UUID;

/** A doctor's account as the API shows it: never the password or its hash. */
public record Doctor(UUID id, String fullName, String email, Instant createdAt) {}
