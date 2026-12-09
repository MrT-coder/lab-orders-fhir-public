package com.jbmllnube.laborders.shl;

import java.util.Optional;

/** Where encrypted SHL files live, keyed by the random id in their URL. Holds only ciphertext. */
public interface ShlFileStore {

  void put(String id, String jwe);

  Optional<String> get(String id);
}
