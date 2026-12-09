package com.jbmllnube.laborders.vault;

/** What FirmaSegura's transactional request needs about the doctor. Personal data: {@link #toString()} shows none of it. */
public record TransactionalProfile(String identificationNumber, String fingerCode, String email,
    String cellphoneNumber, String city, String address) {

  @Override
  public String toString() {
    return "TransactionalProfile[***]";
  }
}
