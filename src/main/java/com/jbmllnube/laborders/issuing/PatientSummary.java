package com.jbmllnube.laborders.issuing;

import java.time.LocalDate;

/** The patient as written in the order document: enough to recognise the order, not a second patient record. */
public record PatientSummary(String name, String identifier, LocalDate birthDate) {}
