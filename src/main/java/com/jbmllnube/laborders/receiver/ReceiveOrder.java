package com.jbmllnube.laborders.receiver;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.hl7.fhir.r4.model.Practitioner;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Task;

/**
 * Use case at the lab (build plan step 4): open and verify the link, then write the order to the lab's
 * FHIR store for OpenELIS in one transaction. An order already received is not written again, so a
 * second scan cannot reset a Task OpenELIS has accepted (S4). Resource ids come from the signer, so an
 * order that reuses any id the store already holds is refused: it can add records, never replace them.
 * The lab Practitioner OpenELIS polls for is created only if missing. Two concurrent receives of the
 * same order are not serialized (PoC limit).
 */
public final class ReceiveOrder {

  private final OpenShl open;
  private final LabOrderMapper mapper;
  private final LabFhirStore store;
  private final String labName;

  public ReceiveOrder(OpenShl open, LabOrderMapper mapper, LabFhirStore store, String labName) {
    this.open = open;
    this.mapper = mapper;
    this.store = store;
    this.labName = labName;
  }

  public Receipt receive(String link) {
    OpenedOrder opened;
    LabOrder lab;
    try {
      opened = open.open(link);
      lab = mapper.map(opened.order());
    } catch (OrderRejectedException e) {
      throw e;
    } catch (RuntimeException e) {
      // A validly signed document can still be malformed; that is a rejection, never a server error.
      throw new OrderRejectedException("The order could not be read");
    }
    List<String> warnings = new ArrayList<>(opened.warnings());
    warnings.addAll(lab.warnings());
    String taskId = lab.task().getIdPart();
    String signer = opened.verification().signerSubject();

    Optional<Resource> stored = store.read("Task", taskId);
    if (stored.isPresent()) {
      Task received = (Task) stored.get();
      if (!received.getGroupIdentifier().getValue().equals(lab.task().getGroupIdentifier().getValue())) {
        throw new OrderRejectedException("A different order with the same id was already received");
      }
      // Show what the store holds, not what this link says.
      List<String> storedTests = received.getBasedOn().stream()
          .map(ref -> store.read("ServiceRequest", ref.getReferenceElement().getIdPart()))
          .flatMap(Optional::stream).map(ServiceRequest.class::cast).map(ReceiveOrder::describe).toList();
      return new Receipt(taskId, true, signer, storedTests, warnings);
    }

    // Ids come from the signer: an order may only create resources, never replace what the lab holds.
    String ownerId = lab.task().getOwner().getReferenceElement().getIdPart();
    boolean reusesIds = lab.requester().getIdPart().equals(ownerId)
        || lab.resources().stream().anyMatch(r -> store.exists(r.fhirType(), r.getIdPart()));
    if (reusesIds) {
      throw new OrderRejectedException("Order reuses ids already in the lab store");
    }
    List<String> tests = lab.requests().stream().map(ReceiveOrder::describe).toList();
    List<Resource> batch = new ArrayList<>();
    if (!store.exists("Practitioner", ownerId)) {
      Practitioner owner = new Practitioner();
      owner.setId(ownerId);
      owner.addName().setText(labName);
      batch.add(owner);
    }
    batch.addAll(lab.resources());
    store.putAll(batch);
    return new Receipt(taskId, false, signer, tests, warnings);
  }

  private static String describe(ServiceRequest request) {
    return request.getCode().getCodingFirstRep().getCode() + " " + request.getCode().getCodingFirstRep().getDisplay();
  }
}
