package com.jbmllnube.laborders.emr;

/** The EMR has no active order group with that id for this doctor. */
public class EmrOrderNotFoundException extends RuntimeException {

  public EmrOrderNotFoundException() {
    super("No such OpenMRS order for this doctor");
  }
}
