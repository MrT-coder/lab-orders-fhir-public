package com.jbmllnube.laborders.vault;

import java.util.Arrays;
import java.util.Optional;

/** The two kinds of secret a doctor can seal; each is bound into the ciphertext so one cannot stand in for the other. */
public enum SecretKind {
  /** The doctor's own PKCS#12 file and its password. */
  OWN_CERTIFICATE("own-certificate"),
  /** The data a FirmaSegura transactional signature request needs. */
  TRANSACTIONAL_PROFILE("transactional-profile");

  private final String slug;

  SecretKind(String slug) {
    this.slug = slug;
  }

  /** The name used in URLs. */
  public String slug() {
    return slug;
  }

  public static Optional<SecretKind> fromSlug(String slug) {
    return Arrays.stream(values()).filter(kind -> kind.slug.equals(slug)).findFirst();
  }
}
