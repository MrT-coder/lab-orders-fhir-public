package com.jbmllnube.laborders.issuing;

/** The doctor chose the transactional route but has not enrolled a transactional profile. */
public class ProfileNotEnrolledException extends RuntimeException {

  public ProfileNotEnrolledException() {
    super("No transactional profile is enrolled; enrol your transactional profile first");
  }
}
