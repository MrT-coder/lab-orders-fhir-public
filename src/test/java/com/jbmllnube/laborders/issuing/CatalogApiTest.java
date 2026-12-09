package com.jbmllnube.laborders.issuing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbmllnube.laborders.evaluation.ClinicCatalog;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** S2, S6: the test catalog lives in the database and is listed through the API. */
class CatalogApiTest extends IssuingApiTestBase {

  @Autowired
  JdbcClient jdbc;

  @Test
  void seededRowsEqualTheClinicCatalogOfTheEvaluation() {
    List<List<String>> rows = jdbc.sql("SELECT local_system, local_code, name, loinc_code, loinc_display, review_status "
        + "FROM catalog_tests ORDER BY position").query((rs, n) -> java.util.Arrays.asList(rs.getString(1),
            rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6))).list();

    List<List<String>> expected = ClinicCatalog.ENTRIES.stream()
        .map(e -> java.util.Arrays.asList(ClinicCatalog.LOCAL_SYSTEM, e.code(), e.name(), e.loinc(), e.loincDisplay(),
            e.status() == null ? null : e.status().name())).toList();
    assertThat(rows).hasSize(30).isEqualTo(expected);
  }

  @Test
  void theCatalogListsEveryTestAndSaysWhichCanBeOrdered() throws Exception {
    SignedIn doctor = signUpAndLogin();

    JsonNode tests = JSON.readTree(mvc.perform(get("/api/catalog").header("Authorization", doctor.bearer()))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

    assertThat(tests).hasSize(30);
    JsonNode glucose = byCode(tests, "GLU");
    assertThat(glucose.get("name").asText()).isEqualTo("Glucosa");
    assertThat(glucose.get("localSystem").asText()).isEqualTo(ClinicCatalog.LOCAL_SYSTEM);
    assertThat(glucose.get("loincCode").asText()).isEqualTo("2345-7");
    assertThat(glucose.get("loincDisplay").asText()).isEqualTo("Glucose [Mass/volume] in Serum or Plasma");
    assertThat(glucose.get("orderable").asBoolean()).isTrue();
    // Proposed but not confirmed by a person, and not mapped at all: listed, not orderable.
    assertThat(byCode(tests, "EMO").get("orderable").asBoolean()).isFalse();
    assertThat(byCode(tests, "EMO").get("loincCode").asText()).isEqualTo("24357-6");
    assertThat(byCode(tests, "COPRO").get("orderable").asBoolean()).isFalse();
    assertThat(byCode(tests, "COPRO").get("loincCode").isNull()).isTrue();
    assertThat(tests.findValuesAsText("code")).containsExactlyElementsOf(ClinicCatalog.ENTRIES.stream().map(ClinicCatalog.Entry::code).toList());
  }

  @Test
  void theCatalogNeedsAToken() throws Exception {
    mvc.perform(get("/api/catalog")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/catalog").header("Authorization", "Bearer nope")).andExpect(status().isUnauthorized());
  }

  private static JsonNode byCode(JsonNode tests, String code) {
    for (JsonNode test : tests) {
      if (code.equals(test.get("code").asText())) {
        return test;
      }
    }
    throw new AssertionError("no test " + code);
  }
}
