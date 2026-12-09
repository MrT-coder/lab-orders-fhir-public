package com.jbmllnube.laborders.web;

import java.util.regex.Pattern;

/** SHL file ids are 32 random bytes in unpadded base64url: exactly 43 characters of [A-Za-z0-9_-]. */
final class ShlIds {

  private static final Pattern VALID = Pattern.compile("[A-Za-z0-9_-]{43}");

  private ShlIds() {}

  static boolean isValid(String id) {
    return id != null && VALID.matcher(id).matches();
  }
}
