package com.jbmllnube.laborders.receiver;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.time.Instant;
import java.util.Base64;

/** The decoded {@code shlink:/} payload: where the file is, its key, and the optional {@code exp} hint. */
record ShlLink(URI url, byte[] key, Instant exp) {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String SCHEME = "shlink:/";

  /** Accepts a bare {@code shlink:/...} or a viewer URL that carries it after {@code #}. */
  static ShlLink parse(String text) {
    String trimmed = text == null ? "" : text.strip();
    int hash = trimmed.indexOf('#');
    String link = trimmed.startsWith(SCHEME) ? trimmed : hash >= 0 ? trimmed.substring(hash + 1) : "";
    if (!link.startsWith(SCHEME)) {
      throw new OrderRejectedException("Not a SMART Health Link");
    }
    JsonNode payload;
    try {
      payload = JSON.readTree(Base64.getUrlDecoder().decode(link.substring(SCHEME.length())));
    } catch (Exception e) {
      throw new OrderRejectedException("Not a SMART Health Link");
    }
    if (payload == null || !payload.isObject() || !payload.path("url").isTextual() || !payload.path("key").isTextual()) {
      throw new OrderRejectedException("Not a SMART Health Link");
    }
    String flag = payload.path("flag").asText("");
    if (!flag.contains("U") || flag.contains("P")) {
      throw new OrderRejectedException("Only links with the U flag are supported");
    }
    String key = payload.get("key").asText();
    byte[] keyBytes;
    try {
      keyBytes = key.length() == 43 ? Base64.getUrlDecoder().decode(key) : null;
    } catch (IllegalArgumentException e) {
      keyBytes = null;
    }
    if (keyBytes == null || keyBytes.length != 32) {
      throw new OrderRejectedException("Not a SMART Health Link");
    }
    URI url;
    try {
      url = URI.create(payload.get("url").asText());
    } catch (IllegalArgumentException e) {
      throw new OrderRejectedException("Not a SMART Health Link");
    }
    if (!"https".equalsIgnoreCase(url.getScheme()) && !"http".equalsIgnoreCase(url.getScheme())) {
      throw new OrderRejectedException("Not a SMART Health Link");
    }
    Instant exp = payload.path("exp").canConvertToLong() ? Instant.ofEpochSecond(payload.get("exp").asLong()) : null;
    return new ShlLink(url, keyBytes, exp);
  }
}
