package com.jbmllnube.laborders.receiver;

import java.net.URI;
import java.util.Optional;

/** Downloads the encrypted file of a {@code U}-flag link: {@code GET <url>?recipient=...}. Empty when the server has no file. */
public interface ShlFileSource {

  Optional<String> download(URI url, String recipient);
}
