package com.jbmllnube.laborders.mapping;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** Catalog held in memory; used for synthetic data and tests. */
public final class InMemoryLoincMappingCatalog implements LoincMappingCatalog {

  private final Map<LocalTestCode, LoincMapping> mappings = new LinkedHashMap<>();

  public InMemoryLoincMappingCatalog(Collection<LoincMapping> mappings) {
    for (LoincMapping mapping : mappings) {
      if (this.mappings.putIfAbsent(mapping.local(), mapping) != null) {
        throw new IllegalArgumentException("Duplicate mapping for local code " + mapping.local());
      }
    }
  }

  @Override
  public Optional<LoincMapping> find(LocalTestCode code) {
    return Optional.ofNullable(mappings.get(code));
  }
}
