package com.jbmllnube.laborders.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jbmllnube.laborders.receiver.LabFhirStore;
import com.jbmllnube.laborders.receiver.ShlFileSource;
import com.jbmllnube.laborders.shl.IssueShl;
import com.jbmllnube.laborders.shl.IssuedShl;
import com.jbmllnube.laborders.shl.ShlFileStore;
import com.jbmllnube.laborders.signing.LocalDssSigner;
import com.jbmllnube.laborders.signing.SampleOrder;
import com.jbmllnube.laborders.signing.SignedOrder;
import com.jbmllnube.laborders.signing.SignedOrderIssuer;
import com.jbmllnube.laborders.signing.TestCredentials;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.imageio.ImageIO;
import org.hl7.fhir.r4.model.Resource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** S2: the lab pastes the link or uploads the QR photo and sees the result. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("receiver")
@TestPropertySource(properties = {"laborders.receiver.lab-name=Laboratorio Quito",
    "laborders.receiver.owner-id=11111111-1111-4111-8111-111111111111", "laborders.receiver.fhir-url=http://unused"})
class ReceiverPageTest {

  private static final Files FILES = new Files();
  private static final Store STORE = new Store();
  private static SignedOrder order;
  private static SignedOrder evilSigner;

  @Autowired
  MockMvc mvc;

  private final IssueShl issue = new IssueShl(FILES, "https://orders.example.org/shl", Clock.systemUTC(), Duration.ofDays(30));

  @TestConfiguration
  static class Fakes {
    @Bean
    @Primary
    ShlFileSource testSource() {
      return FILES;
    }

    @Bean
    @Primary
    LabFhirStore testStore() {
      return STORE;
    }
  }

  @BeforeAll
  static void signOrders() {
    SignedOrderIssuer signer = new SignedOrderIssuer(new LocalDssSigner());
    order = signer.sign(SampleOrder.xml(), TestCredentials.doctor());
    evilSigner = signer.sign(SampleOrder.xml(), TestCredentials.create("CN=<script>alert(1)</script>,O=X,C=EC"));
  }

  @BeforeEach
  void clear() {
    STORE.resources.clear();
    STORE.transactions.clear();
  }

  @Test
  void showsTheFormAndNotTheIssuer() throws Exception {
    mvc.perform(get("/receiver")).andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith("text/html"))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("name=\"link\"")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("name=\"qr\"")));
    mvc.perform(get("/shl/" + "A".repeat(43)).param("recipient", "x")).andExpect(status().isNotFound());
  }

  @Test
  void servesTheScanControlsAndTheVendoredDecoderOffline() throws Exception {
    mvc.perform(get("/receiver")).andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("id=\"scan-start\"")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("aria-live=\"polite\"")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("capture=\"environment\"")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("name=\"link\"")))
        .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("http"
            + "s://cdn"))));
    for (String asset : List.of("/lab-receiver/scan.js", "/lab-receiver/jsQR.js")) {
      mvc.perform(get(asset)).andExpect(status().isOk())
          .andExpect(content().contentTypeCompatibleWith("text/javascript"));
    }
    mvc.perform(get("/lab-receiver/jsQR.js")).andExpect(content().string(org.hamcrest.Matchers.containsString("jsQR")));
  }

  @Test
  void receivesAPastedLink() throws Exception {
    String html = post(issue.issue(order).uri(), null).andExpect(status().isOk()).andReturn().getResponse()
        .getContentAsString();

    assertThat(html).contains("Order received").contains("CN=Synthetic Doctor").contains("2345-7").contains("718-7");
    assertThat(STORE.transactions).hasSize(1);
  }

  @Test
  void receivesAnUploadedQrPhotoAndSaysWhenItWasAlreadyReceived() throws Exception {
    IssuedShl issued = issue.issue(order);
    post(issued.uri(), null).andExpect(status().isOk());

    String html = post(null, issued.qrPng()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

    assertThat(html).contains("Already received");
    assertThat(STORE.transactions).hasSize(1);
  }

  @Test
  void showsWhyAnOrderIsRejected() throws Exception {
    String html = post("not a link", null).andExpect(status().isUnprocessableContent()).andReturn().getResponse()
        .getContentAsString();

    assertThat(html).contains("Not a SMART Health Link");
    assertThat(STORE.transactions).isEmpty();
  }

  @Test
  void imageWithoutAQrIsRejected() throws Exception {
    ByteArrayOutputStream png = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(50, 50, BufferedImage.TYPE_INT_RGB), "png", png);

    String html = post(null, png.toByteArray()).andExpect(status().isUnprocessableContent()).andReturn().getResponse()
        .getContentAsString();

    assertThat(html).contains("Cannot read a QR code in the image");
  }

  @Test
  void hugeImageIsRejectedBeforeDecoding() throws Exception {
    ByteArrayOutputStream png = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(6000, 10, BufferedImage.TYPE_BYTE_BINARY), "png", png);

    String html = post(null, png.toByteArray()).andExpect(status().isUnprocessableContent()).andReturn().getResponse()
        .getContentAsString();

    assertThat(html).contains("QR image is too large");
  }

  @Test
  void signerNameIsEscaped() throws Exception {
    String html = post(issue.issue(evilSigner).uri(), null).andExpect(status().isOk()).andReturn().getResponse()
        .getContentAsString();

    assertThat(html).doesNotContain("<script>alert").contains("&lt;script");
  }

  @Test
  void crossOriginPostIsRefusedAndWritesNothing() throws Exception {
    mvc.perform(multipart("/receiver").param("link", issue.issue(order).uri()).header("Origin", "https://evil.example"))
        .andExpect(status().isForbidden());

    assertThat(STORE.transactions).isEmpty();
  }

  private org.springframework.test.web.servlet.ResultActions post(String link, byte[] qr) throws Exception {
    var request = multipart("/receiver");
    if (link != null) {
      request.param("link", link);
    }
    if (qr != null) {
      request.file(new MockMultipartFile("qr", "qr.png", "image/png", qr));
    }
    return mvc.perform(request.header("Origin", "http://localhost"));
  }

  static final class Files implements ShlFileStore, ShlFileSource {
    private final Map<String, String> files = new HashMap<>();

    @Override
    public void put(String id, String jwe) {
      files.put(id, jwe);
    }

    @Override
    public Optional<String> get(String id) {
      return Optional.ofNullable(files.get(id));
    }

    @Override
    public Optional<String> download(URI url, String recipient) {
      String path = url.toString();
      return get(path.substring(path.lastIndexOf('/') + 1));
    }
  }

  static final class Store implements LabFhirStore {
    final Map<String, Resource> resources = new LinkedHashMap<>();
    final List<List<Resource>> transactions = new ArrayList<>();

    @Override
    public Optional<Resource> read(String type, String id) {
      return Optional.ofNullable(resources.get(type + "/" + id));
    }

    @Override
    public void putAll(List<Resource> batch) {
      transactions.add(List.copyOf(batch));
      batch.forEach(r -> resources.put(r.fhirType() + "/" + r.getIdPart(), r));
    }
  }
}
