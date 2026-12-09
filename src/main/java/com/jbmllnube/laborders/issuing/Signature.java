package com.jbmllnube.laborders.issuing;

import java.time.Instant;

/** What signing left behind: the SHL id and link (the link holds the file key), its expiry hint and who signed. */
public record Signature(String shlId, String link, Instant exp, Instant signedAt, String signer) {

  @Override
  public String toString() {
    return "Signature[shlId=" + shlId + ", signedAt=" + signedAt + ", signer=" + signer + "]";
  }
}
