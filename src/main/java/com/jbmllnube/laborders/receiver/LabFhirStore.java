package com.jbmllnube.laborders.receiver;

import java.util.List;
import java.util.Optional;
import org.hl7.fhir.r4.model.Resource;

/** The lab's own FHIR store, the one its LIS polls (D11). */
public interface LabFhirStore {

  /** The stored resource, or empty when the store does not have it. */
  Optional<Resource> read(String type, String id);

  default boolean exists(String type, String id) {
    return read(type, id).isPresent();
  }

  /** Writes every resource with its own id (PUT), all or nothing. */
  void putAll(List<Resource> resources);
}
