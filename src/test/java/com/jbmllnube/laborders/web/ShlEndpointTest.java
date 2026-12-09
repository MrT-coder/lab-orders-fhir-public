package com.jbmllnube.laborders.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jbmllnube.laborders.shl.IssueShl;
import com.jbmllnube.laborders.shl.IssuedShl;
import com.jbmllnube.laborders.shl.ShlAccess;
import com.jbmllnube.laborders.shl.ShlAccessLog;
import com.jbmllnube.laborders.signing.LocalDssSigner;
import com.jbmllnube.laborders.signing.SampleOrder;
import com.jbmllnube.laborders.signing.SignedOrder;
import com.jbmllnube.laborders.signing.SignedOrderIssuer;
import com.jbmllnube.laborders.signing.TestCredentials;
import com.nimbusds.jose.JWEObject;
import com.nimbusds.jose.crypto.DirectDecrypter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class ShlEndpointTest {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static Path storeDir;
  private static SignedOrder order;

  @Autowired
  MockMvc mvc;

  @Autowired
  IssueShl issue;

  @Autowired
  ShlAccessLog accessLog;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) throws Exception {
    storeDir = Files.createTempDirectory("shl-store");
    registry.add("laborders.shl.store-dir", storeDir::toString);
    registry.add("laborders.shl.base-url", () -> "https://orders.example.org/shl");
  }

  @BeforeAll
  static void signOrder() {
    order = new SignedOrderIssuer(new LocalDssSigner()).sign(SampleOrder.xml(), TestCredentials.doctor());
  }

  @Test
  void servesTheEncryptedFileToARecipientAndLogsIt() throws Exception {
    IssuedShl issued = issue.issue(order);
    JsonNode payload = payload(issued.uri());

    String jwe = mvc.perform(get("/shl/" + issued.id()).param("recipient", "Laboratorio Quito"))
        .andExpect(status().isOk())
        .andExpect(content().contentType("application/jose"))
        .andExpect(header().string("Cache-Control", "no-store"))
        .andReturn().getResponse().getContentAsString();

    JWEObject parsed = JWEObject.parse(jwe);
    parsed.decrypt(new DirectDecrypter(Base64.getUrlDecoder().decode(payload.get("key").asText())));
    assertThat(parsed.getPayload().toString()).contains("\"resourceType\":\"Bundle\"");
    assertThat(lastAccess()).satisfies(a -> {
      assertThat(a.id()).isEqualTo(issued.id());
      assertThat(a.recipient()).isEqualTo("Laboratorio Quito");
      assertThat(a.status()).isEqualTo(200);
    });
  }

  @Test
  void issuerDoesNotServeTheReceiverPage() throws Exception {
    mvc.perform(get("/receiver")).andExpect(status().isNotFound());
  }

  @Test
  void requiresARecipient() throws Exception {
    IssuedShl issued = issue.issue(order);

    mvc.perform(get("/shl/" + issued.id())).andExpect(status().isBadRequest());
    mvc.perform(get("/shl/" + issued.id()).param("recipient", "  ")).andExpect(status().isBadRequest());

    assertThat(lastAccess().status()).isEqualTo(400);
  }

  @Test
  void unknownLinkIsNotFound() throws Exception {
    String unknown = "A".repeat(43);

    mvc.perform(get("/shl/" + unknown).param("recipient", "Lab")).andExpect(status().isNotFound());

    assertThat(lastAccess()).satisfies(a -> {
      assertThat(a.id()).isEqualTo(unknown);
      assertThat(a.status()).isEqualTo(404);
    });
  }

  @Test
  void malformedIdIsNotFoundAndNeverReachesTheFileSystem() throws Exception {
    mvc.perform(get("/shl/..%2F..%2Fetc%2Fpasswd").param("recipient", "Lab")).andExpect(status().isNotFound());
    mvc.perform(get("/shl/short").param("recipient", "Lab")).andExpect(status().isNotFound());
  }

  @Test
  void recipientCannotForgeLogLines() throws Exception {
    IssuedShl issued = issue.issue(order);

    mvc.perform(get("/shl/" + issued.id()).param("recipient", "Lab\n2026-01-01 fake entry")).andExpect(status().isOk());

    assertThat(lastAccess().recipient()).isEqualTo("Lab 2026-01-01 fake entry");
    List<String> lines = Files.readAllLines(storeDir.resolve("access.log"));
    assertThat(lines).noneMatch(l -> l.startsWith("2026-01-01 fake entry"));
  }

  private ShlAccess lastAccess() {
    List<ShlAccess> all = accessLog.all();
    return all.get(all.size() - 1);
  }

  private static JsonNode payload(String uri) throws Exception {
    return JSON.readTree(Base64.getUrlDecoder().decode(uri.substring("shlink:/".length())));
  }
}
