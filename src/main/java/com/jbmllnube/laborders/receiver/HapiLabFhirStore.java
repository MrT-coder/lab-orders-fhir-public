package com.jbmllnube.laborders.receiver;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.client.api.ServerValidationModeEnum;
import ca.uhn.fhir.rest.server.exceptions.BaseServerResponseException;
import ca.uhn.fhir.rest.server.exceptions.ResourceGoneException;
import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;
import java.util.List;
import java.util.Optional;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Resource;

/** The lab's FHIR store over REST: reads to check existence, one transaction Bundle of PUTs to write. */
public final class HapiLabFhirStore implements LabFhirStore {

  private final IGenericClient client;

  public HapiLabFhirStore(String baseUrl) {
    FhirContext ctx = FhirContext.forR4();
    // The store is ours to configure; skip the conformance fetch HAPI does before the first call.
    ctx.getRestfulClientFactory().setServerValidationMode(ServerValidationModeEnum.NEVER);
    this.client = ctx.newRestfulGenericClient(baseUrl);
  }

  @Override
  public Optional<Resource> read(String type, String id) {
    try {
      return Optional.of((Resource) client.read().resource(type).withId(id).execute());
    } catch (ResourceNotFoundException | ResourceGoneException e) {
      return Optional.empty();
    } catch (BaseServerResponseException e) {
      throw new LabStoreException("Lab FHIR store answered " + e.getStatusCode() + " reading " + type);
    } catch (RuntimeException e) {
      throw new LabStoreException("Lab FHIR store unreachable");
    }
  }

  @Override
  public void putAll(List<Resource> resources) {
    Bundle transaction = new Bundle().setType(Bundle.BundleType.TRANSACTION);
    for (Resource r : resources) {
      String url = r.fhirType() + "/" + r.getIdPart();
      transaction.addEntry().setFullUrl(url).setResource(r).getRequest()
          .setMethod(Bundle.HTTPVerb.PUT).setUrl(url);
    }
    try {
      client.transaction().withBundle(transaction).execute();
    } catch (BaseServerResponseException e) {
      throw new LabStoreException("Lab FHIR store answered " + e.getStatusCode() + " writing the order");
    } catch (RuntimeException e) {
      throw new LabStoreException("Lab FHIR store unreachable");
    }
  }
}
