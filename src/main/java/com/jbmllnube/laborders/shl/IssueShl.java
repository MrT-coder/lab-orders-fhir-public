package com.jbmllnube.laborders.shl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jbmllnube.laborders.signing.SignedOrder;
import com.nimbusds.jose.EncryptionMethod;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWEAlgorithm;
import com.nimbusds.jose.JWEHeader;
import com.nimbusds.jose.JWEObject;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.crypto.DirectEncrypter;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

/**
 * Issues a SMART Health Link for a signed order (build plan step 3): wraps it as an SHL file,
 * encrypts it (JWE {@code dir} + {@code A256GCM}) with a fresh key, stores the ciphertext under a fresh
 * 256-bit id, and returns the {@code shlink:/} URI with the {@code U} flag and its QR. The payload
 * holds no patient data (D7): only url, key, exp, flag and version.
 */
public final class IssueShl {

  static final int MAX_URL_LENGTH = 128;
  private static final int ID_LENGTH = 43;
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Base64.Encoder BASE64URL = Base64.getUrlEncoder().withoutPadding();

  private final ShlFileStore store;
  private final String baseUrl;
  private final Clock clock;
  private final Duration expHint;
  private final SecureRandom random = new SecureRandom();

  /**
   * @param baseUrl public URL files are served under, without a trailing slash
   * @param expHint how far ahead {@code exp} is set; a staleness hint only, not enforced (D7)
   */
  public IssueShl(ShlFileStore store, String baseUrl, Clock clock, Duration expHint) {
    this.store = store;
    this.baseUrl = baseUrl.replaceAll("/+$", "");
    this.clock = clock;
    this.expHint = expHint;
    if (this.baseUrl.length() + 1 + ID_LENGTH > MAX_URL_LENGTH) {
      throw new IllegalArgumentException("Base URL too long: links would exceed " + MAX_URL_LENGTH + " characters");
    }
  }

  public IssuedShl issue(SignedOrder order) {
    byte[] key = randomBytes(32);
    String id = BASE64URL.encodeToString(randomBytes(32));
    store.put(id, encrypt(ShlFile.json(order), key));

    Instant exp = clock.instant().plus(expHint);
    ObjectNode payload = JSON.createObjectNode();
    payload.put("url", baseUrl + "/" + id);
    payload.put("key", BASE64URL.encodeToString(key));
    payload.put("exp", exp.getEpochSecond());
    payload.put("flag", "U");
    payload.put("v", 1);
    String uri;
    try {
      uri = "shlink:/" + BASE64URL.encodeToString(JSON.writeValueAsBytes(payload));
    } catch (Exception e) {
      throw new IllegalStateException("Cannot write the SHL payload", e);
    }
    return new IssuedShl(id, uri, exp, ShlQr.png(uri));
  }

  private static String encrypt(byte[] json, byte[] key) {
    JWEHeader header = new JWEHeader.Builder(JWEAlgorithm.DIR, EncryptionMethod.A256GCM)
        .contentType("application/fhir+json").build();
    JWEObject jwe = new JWEObject(header, new Payload(json));
    try {
      jwe.encrypt(new DirectEncrypter(key));
    } catch (JOSEException e) {
      throw new IllegalStateException("Cannot encrypt the SHL file", e);
    }
    return jwe.serialize();
  }

  private byte[] randomBytes(int size) {
    byte[] bytes = new byte[size];
    random.nextBytes(bytes);
    return bytes;
  }
}
