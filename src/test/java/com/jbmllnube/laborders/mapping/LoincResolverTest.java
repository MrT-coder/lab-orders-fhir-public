package com.jbmllnube.laborders.mapping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LoincResolverTest {

  private static final String LOCAL = "urn:example:clinic-tests";
  private static final LocalTestCode GLUCOSE = new LocalTestCode(LOCAL, "GLU");
  private static final LocalTestCode HEMOGLOBIN = new LocalTestCode(LOCAL, "HGB");
  private static final LocalTestCode TSH = new LocalTestCode(LOCAL, "TSH");

  private final InMemoryLoincMappingCatalog catalog = new InMemoryLoincMappingCatalog(List.of(
      new LoincMapping(GLUCOSE, "2345-7", "Glucose [Mass/volume] in Serum or Plasma", ReviewStatus.REVIEWED),
      new LoincMapping(HEMOGLOBIN, "718-7", "Hemoglobin [Mass/volume] in Blood", ReviewStatus.REVIEWED),
      new LoincMapping(TSH, "3016-3", "Thyrotropin [Units/volume] in Serum or Plasma", ReviewStatus.PROPOSED)));

  private final LoincResolver resolver = new LoincResolver(catalog);

  @Test
  void resolvesEveryTestWhenAllMappingsAreReviewed() {
    Map<LocalTestCode, LoincMapping> resolved = resolver.resolveAll(List.of(GLUCOSE, HEMOGLOBIN));

    assertThat(resolved).containsOnlyKeys(GLUCOSE, HEMOGLOBIN);
    assertThat(resolved.get(GLUCOSE).loincCode()).isEqualTo("2345-7");
    assertThat(resolved.get(HEMOGLOBIN).loincCode()).isEqualTo("718-7");
  }

  @Test
  void rejectsTheOrderNamingEveryUnmappedAndUnreviewedCode() {
    LocalTestCode unknown = new LocalTestCode(LOCAL, "XYZ");

    assertThatThrownBy(() -> resolver.resolveAll(List.of(GLUCOSE, TSH, unknown)))
        .isInstanceOfSatisfying(UnresolvedTestsException.class, e -> {
          assertThat(e.unmapped()).containsExactly(unknown);
          assertThat(e.unreviewed()).containsExactly(TSH);
          assertThat(e.getMessage())
              .contains("urn:example:clinic-tests|XYZ")
              .contains("urn:example:clinic-tests|TSH");
        });
  }

  @Test
  void rejectsAnEmptyOrder() {
    assertThatThrownBy(() -> resolver.resolveAll(List.of()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("at least one test");
  }
}
