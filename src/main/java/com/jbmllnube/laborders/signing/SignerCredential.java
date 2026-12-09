package com.jbmllnube.laborders.signing;

import java.util.Objects;

/**
 * The signer's PKCS#12 file and its password, handed over for one request only. The signing API is
 * stateless (D5): nothing here is stored by this service or by the provider.
 */
public record SignerCredential(byte[] pkcs12, char[] password) {

  public SignerCredential {
    Objects.requireNonNull(pkcs12, "pkcs12");
    Objects.requireNonNull(password, "password");
  }

  @Override
  public String toString() {
    return "SignerCredential[pkcs12=" + pkcs12.length + " bytes, password=***]";
  }
}
