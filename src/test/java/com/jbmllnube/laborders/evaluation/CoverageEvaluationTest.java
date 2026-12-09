package com.jbmllnube.laborders.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import com.jbmllnube.laborders.mapping.LoincResolver;
import com.jbmllnube.laborders.mapping.ReviewStatus;
import com.jbmllnube.laborders.mapping.UnresolvedTestsException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Measurement 2: LOINC mapping coverage. On the clinic side, how many tests of the synthetic catalog can be
 * ordered (reviewed mapping) and what the resolver does with the rest. On the lab side, how many of those
 * tests the OpenELIS catalog would import, read from an export of its active tests: OpenELIS matches a test only
 * by LOINC and leaves an order waiting when a code matches more than one test.
 */
class CoverageEvaluationTest {

  private static final Path OPENELIS_EXPORT = Path.of("research/evaluation/2026-12-08/openelis-active-tests.csv");

  @Test
  void measuresMappingCoverageOnBothSides() throws IOException {
    List<ClinicCatalog.Entry> catalog = ClinicCatalog.ENTRIES;
    long reviewed = catalog.stream().filter(e -> e.status() == ReviewStatus.REVIEWED).count();
    long proposed = catalog.stream().filter(e -> e.status() == ReviewStatus.PROPOSED).count();
    long unmapped = catalog.stream().filter(e -> !e.mapped()).count();

    LoincResolver resolver = new LoincResolver(ClinicCatalog.mappings());
    UnresolvedTestsException refused = null;
    try {
      resolver.resolveAll(catalog.stream().map(ClinicCatalog.Entry::local).toList());
    } catch (UnresolvedTestsException e) {
      refused = e;
    }
    assertThat(refused).as("an order with every catalog test is refused as a whole").isNotNull();

    List<String[]> rows = Files.readAllLines(OPENELIS_EXPORT, StandardCharsets.UTF_8).stream().skip(1)
        .map(line -> line.split(",", 3)).toList();
    Map<String, Long> testsPerLoinc = rows.stream().filter(r -> !r[1].isBlank())
        .collect(Collectors.groupingBy(r -> r[1], Collectors.counting()));
    Map<String, List<String>> outcome = catalog.stream().filter(e -> e.status() == ReviewStatus.REVIEWED)
        .collect(Collectors.groupingBy(e -> labOutcome(testsPerLoinc.getOrDefault(e.loinc(), 0L)), LinkedHashMap::new,
            Collectors.mapping(ClinicCatalog.Entry::code, Collectors.toList())));

    Map<String, Object> clinic = new LinkedHashMap<>();
    clinic.put("tests", catalog.size());
    clinic.put("reviewed", reviewed);
    clinic.put("proposed", proposed);
    clinic.put("unmapped", unmapped);
    clinic.put("orderable_share", (double) reviewed / catalog.size());
    clinic.put("resolver_on_whole_catalog", refused.getMessage());

    Map<String, Object> lab = new LinkedHashMap<>();
    lab.put("openelis_active_tests", rows.size());
    lab.put("openelis_tests_with_loinc", rows.stream().filter(r -> !r[1].isBlank()).count());
    lab.put("openelis_distinct_loinc", testsPerLoinc.size());
    lab.put("clinic_reviewed_tests_by_lab_outcome", outcome);
    lab.put("clinic_reviewed_importable_share",
        (double) outcome.getOrDefault("imported", List.of()).size() / reviewed);

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("measurement", "LOINC mapping coverage: synthetic clinic catalog and the OpenELIS catalog it is sent to");
    out.put("openelis_export", OPENELIS_EXPORT.toString());
    out.put("clinic", clinic);
    out.put("lab", lab);
    EvaluationOutput.write("2-coverage", out);

    assertThat(reviewed + proposed + unmapped).isEqualTo(catalog.size());
  }

  private static String labOutcome(long matchingTests) {
    return matchingTests == 0 ? "rejected (no test with this LOINC)"
        : matchingTests == 1 ? "imported" : "waits for a specimen (LOINC on several tests)";
  }
}
