package com.jbmllnube.laborders.receiver;

import java.util.ArrayList;
import java.util.List;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Practitioner;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.Task;

/** The order as the lab's store holds it for OpenELIS (S3), with what may make OpenELIS reject it. */
public record LabOrder(Task task, Patient patient, Practitioner requester, List<ServiceRequest> requests,
    List<String> warnings) {

  public LabOrder {
    requests = List.copyOf(requests);
    warnings = List.copyOf(warnings);
  }

  /** In write order: what the Task points to first, the Task last. */
  public List<Resource> resources() {
    List<Resource> all = new ArrayList<>();
    all.add(patient);
    all.add(requester);
    all.addAll(requests);
    all.add(task);
    return all;
  }
}
