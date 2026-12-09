package com.jbmllnube.laborders.issuing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** S2, S6: the API is described by an OpenAPI document that lists every /api endpoint and the bearer scheme. */
class OrderApiDocumentTest extends IssuingApiTestBase {

  @Test
  void theOpenApiDocumentListsEveryEndpointAndTheBearerScheme() throws Exception {
    JsonNode doc = JSON.readTree(mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn().getResponse()
        .getContentAsString());

    List<String> paths = new ArrayList<>();
    doc.get("paths").fieldNames().forEachRemaining(paths::add);
    assertThat(paths).contains("/api/doctors", "/api/sessions", "/api/sessions/current", "/api/me", "/api/me/vault",
        "/api/me/vault/own-certificate", "/api/me/vault/transactional-profile", "/api/me/vault/{kind}", "/api/catalog",
        "/api/patients", "/api/orders", "/api/orders/{id}", "/api/orders/{id}/signature", "/api/orders/{id}/qr.png");
    assertThat(paths).allMatch(p -> p.startsWith("/api/"));
    assertThat(doc.at("/paths/~1api~1orders/post/requestBody/content").has("application/fhir+json")).isTrue();
    assertThat(doc.at("/paths/~1api~1orders/post/requestBody/content").has("application/json")).isTrue();
    JsonNode bearer = doc.at("/components/securitySchemes/bearerAuth");
    assertThat(bearer.get("type").asText()).isEqualTo("http");
    assertThat(bearer.get("scheme").asText()).isEqualTo("bearer");
    assertThat(doc.at("/paths/~1api~1orders/get/security").toString()).contains("bearerAuth");
  }

  @Test
  void swaggerUiIsServed() throws Exception {
    mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
  }
}
