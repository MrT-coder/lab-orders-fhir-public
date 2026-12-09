package com.jbmllnube.laborders.patient;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Port: patients are stored per doctor and every query is scoped to one. */
public interface PatientRepository {

  /** @throws DuplicatePatientException when the doctor already has a patient with the same identifier */
  void insert(UUID doctorId, ClinicPatient patient);

  /** The doctor's patients whose name or identifier contains the text (empty text: all of them), at most {@code limit}. */
  List<ClinicPatient> search(UUID doctorId, String text, int limit);

  Optional<ClinicPatient> find(UUID doctorId, UUID id);
}
