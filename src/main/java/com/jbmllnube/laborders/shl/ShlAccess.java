package com.jbmllnube.laborders.shl;

import java.time.Instant;

/** One attempt to open a link: when, which id, who said they were (the {@code recipient}), and the answer. */
public record ShlAccess(Instant at, String id, String recipient, int status) {}
