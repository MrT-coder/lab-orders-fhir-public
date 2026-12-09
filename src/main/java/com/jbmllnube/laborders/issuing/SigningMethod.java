package com.jbmllnube.laborders.issuing;

import java.util.Arrays;
import java.util.Optional;

/** How a doctor signs: with the certificate sealed in the vault, or with a transactional signature request. */
public enum SigningMethod {
  OWN_CERTIFICATE("own-certificate"),
  TRANSACTIONAL("transactional");

  private final String slug;

  SigningMethod(String slug) {
    this.slug = slug;
  }

  public String slug() {
    return slug;
  }

  public static Optional<SigningMethod> fromSlug(String slug) {
    return Arrays.stream(values()).filter(m -> m.slug.equals(slug)).findFirst();
  }
}
