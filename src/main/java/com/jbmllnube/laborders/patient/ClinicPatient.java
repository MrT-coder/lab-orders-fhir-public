package com.jbmllnube.laborders.patient;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** A patient of one doctor. The doctor is not part of what the API shows. */
public record ClinicPatient(UUID id, String givenName, String familyName, String identifierSystem,
    String identifierValue, String gender, LocalDate birthDate, Instant createdAt) {}
