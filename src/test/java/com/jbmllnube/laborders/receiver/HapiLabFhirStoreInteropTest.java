package com.jbmllnube.laborders.receiver;

import static org.assertj.core.api.Assertions.assertThat;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import com.jbmllnube.laborders.shl.IssueShl;
import com.jbmllnube.laborders.signing.LocalDssSigner;
import com.jbmllnube.laborders.signing.SampleOrder;
import com.jbmllnube.laborders.signing.SignedOrderIssuer;
import com.jbmllnube.laborders.signing.TestCredentials;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Task;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * Against a real HAPI server (S3): the order is written, and found the way OpenELIS polls for it
 * ({@code Task?status=requested&owner=Practitioner/<id>}, then reads of basedOn, for and requester).
 * Opt-in: runs only when LAB_FHIR_URL is set, for example a local {@code hapiproject/hapi:v7.4.0}.
 */
@EnabledIfEnvironmentVariable(named = "LAB_FHIR_URL", matches = ".+")
class HapiLabFhirStoreInteropTest {

  private final String base = System.getenv("LAB_FHIR_URL");
  private final String owner = UUID.randomUUID().toString();
  private final OpenShlTest.Files files = new OpenShlTest.Files();
  private final IssueShl issue = new IssueShl(files, "https://orders.example.org/shl", Clock.systemUTC(), Duration.ofDays(30));
  private final ReceiveOrder receive = new ReceiveOrder(new OpenShl(files, "Laboratorio Quito", Clock.systemUTC()),
      new LabOrderMapper(owner), new HapiLabFhirStore(base), "Laboratorio Quito");

  @Test
  void receivedOrderIsFoundTheWayOpenElisPollsForIt() {
    String link = issue.issue(new SignedOrderIssuer(new LocalDssSigner()).sign(SampleOrder.xml(), TestCredentials.doctor())).uri();

    Receipt receipt = receive.receive(link);

    IGenericClient client = FhirContext.forR4().newRestfulGenericClient(base);
    Bundle found = client.search().forResource(Task.class)
        .where(Task.STATUS.exactly().code("requested"))
        .and(Task.OWNER.hasAnyOfIds("Practitioner/" + owner))
        .returnBundle(Bundle.class).execute();
    assertThat(found.getEntry()).singleElement()
        .satisfies(e -> assertThat(e.getResource().getIdElement().getIdPart()).isEqualTo(receipt.taskId()));
    Task task = (Task) found.getEntryFirstRep().getResource();
    for (Reference ref : task.getBasedOn()) {
      ServiceRequest sr = client.read().resource(ServiceRequest.class).withId(ref.getReferenceElement().getIdPart()).execute();
      assertThat(sr.getCode().getCodingFirstRep().getSystem()).isEqualTo("http://loinc.org");
    }
    Patient patient = client.read().resource(Patient.class).withId(task.getFor().getReferenceElement().getIdPart()).execute();
    assertThat(UUID.fromString(patient.getIdPart())).isNotNull();
    assertThat(patient.getIdentifier()).anySatisfy(id -> assertThat(id.getType().getCodingFirstRep().getCode()).isEqualTo("externalId"));

    assertThat(receive.receive(link).alreadyReceived()).isTrue();
  }
}
