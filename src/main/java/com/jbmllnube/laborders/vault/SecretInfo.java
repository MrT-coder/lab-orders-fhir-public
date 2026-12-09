package com.jbmllnube.laborders.vault;

import java.time.Instant;
import java.util.Map;

/** What the API may show about a sealed secret: its kind and clear metadata, never the secret. */
public record SecretInfo(SecretKind kind, Map<String, String> metadata, Instant updatedAt) {}
