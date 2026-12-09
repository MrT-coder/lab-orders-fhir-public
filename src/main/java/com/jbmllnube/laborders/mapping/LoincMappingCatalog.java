package com.jbmllnube.laborders.mapping;

import java.util.Optional;

/** Port: where the clinic's local-to-LOINC mappings are kept. */
public interface LoincMappingCatalog {

  Optional<LoincMapping> find(LocalTestCode code);
}
