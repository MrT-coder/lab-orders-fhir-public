package com.jbmllnube.laborders.emr;

/** The EMR link is switched off: no OpenMRS base URL is configured. */
public class EmrNotConfiguredException extends RuntimeException {

  public EmrNotConfiguredException() {
    super("OpenMRS import is not configured on this server");
  }
}
