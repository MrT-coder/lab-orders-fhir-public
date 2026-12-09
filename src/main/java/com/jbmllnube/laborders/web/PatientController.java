package com.jbmllnube.laborders.web;

import com.jbmllnube.laborders.patient.ClinicPatient;
import com.jbmllnube.laborders.patient.Patients;
import io.swagger.v3.oas.annotations.Operation;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in doctor's own patients. */
@RestController
@RequestMapping("/api/patients")
@Profile("!receiver")
class PatientController {

  private final Patients patients;
  private final BearerAuth auth;

  PatientController(Patients patients, BearerAuth auth) {
    this.patients = patients;
    this.auth = auth;
  }

  record PatientRequest(String givenName, String familyName, String identifierSystem, String identifierValue,
      String gender, String birthDate) {}

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(summary = "Create a patient", description = "gender is male, female, other or unknown; birthDate is "
      + "yyyy-mm-dd. The identifier (system and value) must be unique among the doctor's patients.")
  ClinicPatient create(@RequestHeader(value = "Authorization", required = false) String authorization,
      @RequestBody PatientRequest request) {
    return patients.create(auth.authenticate(authorization).doctor().id(), request.givenName(), request.familyName(),
        request.identifierSystem(), request.identifierValue(), request.gender(), request.birthDate());
  }

  @GetMapping
  @Operation(summary = "Search the doctor's patients", description = "q matches part of the name or the identifier "
      + "value, ignoring case; without q every patient is listed (at most 100).")
  List<ClinicPatient> search(@RequestHeader(value = "Authorization", required = false) String authorization,
      @RequestParam(value = "q", required = false) String q) {
    return patients.search(auth.authenticate(authorization).doctor().id(), q);
  }
}
