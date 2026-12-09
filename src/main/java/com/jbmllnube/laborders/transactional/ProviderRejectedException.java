package com.jbmllnube.laborders.transactional;

import java.util.List;

/**
 * The provider refused the data of a request. Only the names of the offending fields are kept: the provider's own
 * message may echo personal data.
 */
public class ProviderRejectedException extends RuntimeException {

  private final List<String> fields;

  public ProviderRejectedException(List<String> fields) {
    super("The signature provider did not accept the request data");
    this.fields = List.copyOf(fields);
  }

  public List<String> fields() {
    return fields;
  }
}
