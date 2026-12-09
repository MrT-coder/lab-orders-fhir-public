package com.jbmllnube.laborders.patient;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** A doctor's own patients: create with validation, and search by name or identifier. */
public class Patients {

  static final int MAX_NAME_LENGTH = 100;
  static final int MAX_SYSTEM_LENGTH = 200;
  static final int MAX_IDENTIFIER_LENGTH = 64;
  static final int MAX_QUERY_LENGTH = 100;
  static final int MAX_RESULTS = 100;
  private static final Set<String> GENDERS = Set.of("male", "female", "other", "unknown");

  private final PatientRepository repository;
  private final Clock clock;

  public Patients(PatientRepository repository, Clock clock) {
    this.repository = repository;
    this.clock = clock;
  }

  public ClinicPatient create(UUID doctorId, String givenName, String familyName, String identifierSystem,
      String identifierValue, String gender, String birthDate) {
    Map<String, String> errors = new LinkedHashMap<>();
    String given = text(givenName, "givenName", MAX_NAME_LENGTH, errors);
    String family = text(familyName, "familyName", MAX_NAME_LENGTH, errors);
    String system = text(identifierSystem, "identifierSystem", MAX_SYSTEM_LENGTH, errors);
    String value = text(identifierValue, "identifierValue", MAX_IDENTIFIER_LENGTH, errors);
    String normalizedGender = gender == null ? "" : gender.trim().toLowerCase(java.util.Locale.ROOT);
    if (!GENDERS.contains(normalizedGender)) {
      errors.put("gender", "must be one of male, female, other, unknown");
    }
    LocalDate born = null;
    if (birthDate == null || birthDate.isBlank()) {
      errors.put("birthDate", "is required (yyyy-mm-dd)");
    } else {
      try {
        born = LocalDate.parse(birthDate.trim());
        if (born.isAfter(LocalDate.now(clock))) {
          errors.put("birthDate", "must not be in the future");
          born = null;
        } else if (born.getYear() < 1880) {
          errors.put("birthDate", "is not plausible");
          born = null;
        }
      } catch (DateTimeException e) {
        errors.put("birthDate", "must be a date as yyyy-mm-dd");
      }
    }
    if (!errors.isEmpty()) {
      throw new InvalidPatientException(errors);
    }
    ClinicPatient patient = new ClinicPatient(UUID.randomUUID(), given, family, system, value, normalizedGender, born,
        clock.instant());
    repository.insert(doctorId, patient);
    return patient;
  }

  public List<ClinicPatient> search(UUID doctorId, String query) {
    String text = query == null ? "" : query.trim();
    if (text.length() > MAX_QUERY_LENGTH) {
      text = text.substring(0, MAX_QUERY_LENGTH);
    }
    return repository.search(doctorId, text, MAX_RESULTS);
  }

  private static String text(String value, String field, int max, Map<String, String> errors) {
    String trimmed = value == null ? "" : value.trim();
    if (trimmed.isEmpty()) {
      errors.put(field, "must not be blank");
    } else if (trimmed.length() > max) {
      errors.put(field, "must have at most " + max + " characters");
    }
    return trimmed;
  }
}
