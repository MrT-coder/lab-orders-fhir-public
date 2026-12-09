package com.jbmllnube.laborders.issuing;

import java.time.Instant;

/** A registered transactional request: the link where the doctor validates their identity, and until when it works. */
public record TransactionalStart(String validationLink, Instant expiresAt) {}
