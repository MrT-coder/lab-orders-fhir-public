package com.jbmllnube.laborders.receiver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jbmllnube.laborders.shl.IssueShl;
import com.jbmllnube.laborders.signing.LocalDssSigner;
import com.jbmllnube.laborders.signing.SampleOrder;
import com.jbmllnube.laborders.signing.SignedOrder;
import com.jbmllnube.laborders.signing.SignedOrderIssuer;
import com.jbmllnube.laborders.signing.TestCredentials;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.hl7.fhir.r4.model.Practitioner;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.Task;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ReceiveOrderTest {

  private static final String OWNER = "11111111-1111-4111-8111-111111111111";
  private static SignedOrder order;

  private final OpenShlTest.Files files = new OpenShlTest.Files();
  private final IssueShl issue = new IssueShl(files, "https://orders.example.org/shl", Clock.systemUTC(), Duration.ofDays(30));
  private final MemoryLabStore store = new MemoryLabStore();
  private final ReceiveOrder receive = new ReceiveOrder(new OpenShl(files, "Laboratorio Quito", Clock.systemUTC()),
      new LabOrderMapper(OWNER), store, "Laboratorio Quito");

  @BeforeAll
  static void signOrder() {
    order = new SignedOrderIssuer(new LocalDssSigner()).sign(SampleOrder.xml(), TestCredentials.doctor());
  }

  @Test
  void writesTheOrderAndTheLabOwnerInOneTransaction() {
    Receipt receipt = receive.receive(issue.issue(order).uri());

    assertThat(receipt.alreadyReceived()).isFalse();
    assertThat(receipt.signerSubject()).contains("CN=Synthetic Doctor");
    assertThat(receipt.tests()).containsExactly("2345-7 Glucose [Mass/volume] in Serum or Plasma",
        "718-7 Hemoglobin [Mass/volume] in Blood");
    assertThat(store.transactions).hasSize(1);
    assertThat(store.transactions.get(0)).extracting(Resource::fhirType)
        .containsExactly("Practitioner", "Patient", "Practitioner", "ServiceRequest", "ServiceRequest", "Task");
    Practitioner owner = (Practitioner) store.transactions.get(0).get(0);
    assertThat(owner.getIdPart()).isEqualTo(OWNER);
    assertThat(owner.getNameFirstRep().getText()).isEqualTo("Laboratorio Quito");
    Task task = (Task) store.get("Task", receipt.taskId());
    assertThat(task.getStatus()).isEqualTo(Task.TaskStatus.REQUESTED);
  }

  @Test
  void doesNotRecreateAnExistingOwner() {
    store.put(new Practitioner().setId(OWNER));

    receive.receive(issue.issue(order).uri());

    // Only the requester is written; the lab's own Practitioner is left as it is.
    assertThat(store.transactions.get(0).stream().filter(Practitioner.class::isInstance).map(Resource::getIdPart))
        .doesNotContain(OWNER).hasSize(1);
  }

  @Test
  void receivingTheSameOrderAgainWritesNothing() {
    String link = issue.issue(order).uri();
    Receipt first = receive.receive(link);
    ((Task) store.get("Task", first.taskId())).setStatus(Task.TaskStatus.ACCEPTED);

    Receipt second = receive.receive(issue.issue(order).uri());

    assertThat(second.alreadyReceived()).isTrue();
    assertThat(second.taskId()).isEqualTo(first.taskId());
    assertThat(store.transactions).hasSize(1);
    assertThat(((Task) store.get("Task", first.taskId())).getStatus()).isEqualTo(Task.TaskStatus.ACCEPTED);
  }

  @Test
  void alreadyReceivedShowsTheStoredTests() {
    String link = issue.issue(order).uri();
    receive.receive(link);

    assertThat(receive.receive(link).tests()).containsExactly("2345-7 Glucose [Mass/volume] in Serum or Plasma",
        "718-7 Hemoglobin [Mass/volume] in Blood");
  }

  // Verifier blocker 1 (L-verify): a signed order must not overwrite what the lab store already holds.
  @Test
  void orderReusingAStoredPatientIdIsRefusedAndNothingIsOverwritten() {
    String first = SampleOrder.xmlString();
    receive.receive(issue.issue(sign(first)).uri());
    int before = store.transactions.size();
    String second = replaceId(SampleOrder.xmlString(), "Patient", fullUrlOf(first, "Patient"));

    assertThatThrownBy(() -> receive.receive(issue.issue(sign(second)).uri()))
        .isInstanceOf(OrderRejectedException.class).hasMessage("Order reuses ids already in the lab store");
    assertThat(store.transactions).hasSize(before);
  }

  @Test
  void orderWhoseRequesterIsTheLabOwnerIsRefused() {
    String forged = replaceId(SampleOrder.xmlString(), "Practitioner", "urn:uuid:" + OWNER);

    assertThatThrownBy(() -> receive.receive(issue.issue(sign(forged)).uri()))
        .isInstanceOf(OrderRejectedException.class).hasMessage("Order reuses ids already in the lab store");
    assertThat(store.transactions).isEmpty();
  }

  @Test
  void differentOrderWithAReceivedTaskIdIsRefused() {
    String first = SampleOrder.xmlString();
    receive.receive(issue.issue(sign(first)).uri());
    String other = replaceId(SampleOrder.xmlString(), "Composition", fullUrlOf(first, "Composition"));

    assertThatThrownBy(() -> receive.receive(issue.issue(sign(other)).uri()))
        .isInstanceOf(OrderRejectedException.class)
        .hasMessage("A different order with the same id was already received");
    assertThat(store.transactions).hasSize(1);
  }

  // Verifier blocker 3: a validly signed but malformed order is rejected, never a 500.
  @Test
  void signedOrderWithAnEntryWithoutResourceIsRejected() {
    String broken = SampleOrder.xmlString().replace("</Bundle>",
        "<entry><fullUrl value=\"urn:uuid:00000000-0000-4000-8000-000000000009\"/></entry></Bundle>");

    assertThatThrownBy(() -> receive.receive(issue.issue(sign(broken)).uri()))
        .isInstanceOf(OrderRejectedException.class);
    assertThat(store.transactions).isEmpty();
  }

  @Test
  void signedOrderWithDuplicateIdsIsRejected() {
    String xml = SampleOrder.xmlString();
    String firstSr = fullUrlOf(xml, "ServiceRequest");
    int second = xml.indexOf("<fullUrl value=\"", xml.indexOf(firstSr) + firstSr.length());
    String secondSr = xml.substring(second + 16, xml.indexOf('"', second + 16));
    String duplicated = xml.replace(secondSr, firstSr);

    assertThatThrownBy(() -> receive.receive(issue.issue(sign(duplicated)).uri()))
        .isInstanceOf(OrderRejectedException.class).hasMessage("Order document has duplicate ids");
  }

  private static SignedOrder sign(String xml) {
    return new SignedOrderIssuer(new LocalDssSigner()).sign(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8),
        TestCredentials.doctor());
  }

  /** The fullUrl of the first entry holding a resource of this type. */
  private static String fullUrlOf(String xml, String type) {
    int resource = xml.indexOf("<" + type);
    int fullUrl = xml.lastIndexOf("<fullUrl value=\"", resource);
    return xml.substring(fullUrl + 16, xml.indexOf('"', fullUrl + 16));
  }

  /** Replaces every use of the first resource of this type's fullUrl with another one. */
  private static String replaceId(String xml, String type, String newFullUrl) {
    return xml.replace(fullUrlOf(xml, type), newFullUrl);
  }

  @Test
  void rejectedOrderWritesNothing() {
    assertThatThrownBy(() -> receive.receive("not a link")).isInstanceOf(OrderRejectedException.class);

    assertThat(store.transactions).isEmpty();
  }

  static final class MemoryLabStore implements LabFhirStore {
    final Map<String, Resource> resources = new LinkedHashMap<>();
    final List<List<Resource>> transactions = new ArrayList<>();

    @Override
    public java.util.Optional<Resource> read(String type, String id) {
      return java.util.Optional.ofNullable(resources.get(type + "/" + id));
    }

    @Override
    public void putAll(List<Resource> batch) {
      transactions.add(List.copyOf(batch));
      batch.forEach(this::put);
    }

    void put(Resource r) {
      resources.put(r.fhirType() + "/" + r.getIdPart(), r);
    }

    Resource get(String type, String id) {
      return resources.get(type + "/" + id);
    }
  }
}
