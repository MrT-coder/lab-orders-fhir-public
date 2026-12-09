package com.jbmllnube.laborders.mapping;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Resolves the LOINC code of every test in an order. A wrong mapping becomes a wrong test, so only
 * reviewed mappings are accepted, and the order is rejected as a whole if any test cannot be resolved.
 */
public final class LoincResolver {

  private final LoincMappingCatalog catalog;

  public LoincResolver(LoincMappingCatalog catalog) {
    this.catalog = catalog;
  }

  /** Returns the mappings in the order of the input codes; fails naming every unresolved code. */
  public Map<LocalTestCode, LoincMapping> resolveAll(List<LocalTestCode> codes) {
    if (codes.isEmpty()) {
      throw new IllegalArgumentException("An order needs at least one test");
    }
    Map<LocalTestCode, LoincMapping> resolved = new LinkedHashMap<>();
    List<LocalTestCode> unmapped = new ArrayList<>();
    List<LocalTestCode> unreviewed = new ArrayList<>();
    for (LocalTestCode code : codes) {
      Optional<LoincMapping> mapping = catalog.find(code);
      if (mapping.isEmpty()) {
        unmapped.add(code);
      } else if (!mapping.get().isReviewed()) {
        unreviewed.add(code);
      } else {
        resolved.put(code, mapping.get());
      }
    }
    if (!unmapped.isEmpty() || !unreviewed.isEmpty()) {
      throw new UnresolvedTestsException(unmapped, unreviewed);
    }
    return Collections.unmodifiableMap(resolved);
  }
}
