package com.jbmllnube.laborders.evaluation;

import com.jbmllnube.laborders.mapping.InMemoryLoincMappingCatalog;
import com.jbmllnube.laborders.mapping.LocalTestCode;
import com.jbmllnube.laborders.mapping.LoincMapping;
import com.jbmllnube.laborders.mapping.ReviewStatus;
import java.util.ArrayList;
import java.util.List;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.DateType;
import org.hl7.fhir.r4.model.Enumerations.AdministrativeGender;
import org.hl7.fhir.r4.model.HumanName;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Practitioner;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.ServiceRequest;

/**
 * A synthetic test menu of a private clinic, as local codes with their LOINC mappings. It stands in for a
 * real clinic catalog in the evaluation: 30 common tests, of which 27 have a reviewed mapping, 2 have a
 * proposed one that a person has not confirmed (method or panel content differs between labs) and 1 has none.
 */
public final class ClinicCatalog {

  public static final String LOCAL_SYSTEM = "urn:example:clinic-tests";

  /** One test on the menu; {@code loinc} is null when the clinic has no mapping for it. */
  public record Entry(String code, String name, String loinc, String loincDisplay, ReviewStatus status) {

    public LocalTestCode local() {
      return new LocalTestCode(LOCAL_SYSTEM, code);
    }

    public boolean mapped() {
      return loinc != null;
    }
  }

  public static final List<Entry> ENTRIES = List.of(
      reviewed("GLU", "Glucosa", "2345-7", "Glucose [Mass/volume] in Serum or Plasma"),
      reviewed("HGB", "Hemoglobina", "718-7", "Hemoglobin [Mass/volume] in Blood"),
      reviewed("HCT", "Hematocrito", "4544-3", "Hematocrit [Volume Fraction] of Blood by Automated count"),
      reviewed("WBC", "Leucocitos", "6690-2", "Leukocytes [#/volume] in Blood by Automated count"),
      reviewed("PLT", "Plaquetas", "777-3", "Platelets [#/volume] in Blood by Automated count"),
      reviewed("RBC", "Eritrocitos", "789-8", "Erythrocytes [#/volume] in Blood by Automated count"),
      reviewed("LYMP", "Linfocitos %", "736-9", "Lymphocytes/100 leukocytes in Blood by Automated count"),
      reviewed("LYMA", "Linfocitos absolutos", "731-0", "Lymphocytes [#/volume] in Blood by Automated count"),
      reviewed("MONP", "Monocitos %", "5905-5", "Monocytes/100 leukocytes in Blood by Automated count"),
      reviewed("MONA", "Monocitos absolutos", "742-7", "Monocytes [#/volume] in Blood by Automated count"),
      reviewed("CREA", "Creatinina", "2160-0", "Creatinine [Mass/volume] in Serum or Plasma"),
      reviewed("BUN", "Nitrógeno ureico", "3094-0", "Urea nitrogen [Mass/volume] in Serum or Plasma"),
      reviewed("URIC", "Ácido úrico", "3084-1", "Urate [Mass/volume] in Serum or Plasma"),
      reviewed("CHOL", "Colesterol total", "2093-3", "Cholesterol [Mass/volume] in Serum or Plasma"),
      reviewed("TRIG", "Triglicéridos", "2571-8", "Triglyceride [Mass/volume] in Serum or Plasma"),
      reviewed("HDL", "Colesterol HDL", "2085-9", "Cholesterol in HDL [Mass/volume] in Serum or Plasma"),
      reviewed("LDL", "Colesterol LDL calculado", "13457-7",
          "Cholesterol in LDL [Mass/volume] in Serum or Plasma by calculation"),
      reviewed("HBA1C", "Hemoglobina glicosilada", "4548-4", "Hemoglobin A1c/Hemoglobin.total in Blood"),
      reviewed("TSH", "TSH", "3016-3", "Thyrotropin [Units/volume] in Serum or Plasma"),
      reviewed("FT4", "T4 libre", "3024-7", "Thyroxine (T4) free [Mass/volume] in Serum or Plasma"),
      reviewed("ALT", "TGP (ALT)", "1742-6",
          "Alanine aminotransferase [Enzymatic activity/volume] in Serum or Plasma"),
      reviewed("AST", "TGO (AST)", "1920-8",
          "Aspartate aminotransferase [Enzymatic activity/volume] in Serum or Plasma"),
      reviewed("ALP", "Fosfatasa alcalina", "6768-6",
          "Alkaline phosphatase [Enzymatic activity/volume] in Serum or Plasma"),
      reviewed("TBIL", "Bilirrubina total", "1975-2", "Bilirubin.total [Mass/volume] in Serum or Plasma"),
      reviewed("NA", "Sodio", "2951-2", "Sodium [Moles/volume] in Serum or Plasma"),
      reviewed("K", "Potasio", "2823-3", "Potassium [Moles/volume] in Serum or Plasma"),
      reviewed("PSA", "Antígeno prostático específico", "2857-1",
          "Prostate specific Ag [Mass/volume] in Serum or Plasma"),
      new Entry("EMO", "Elemental y microscópico de orina", "24357-6",
          "Urinalysis macro (dipstick) panel - Urine", ReviewStatus.PROPOSED),
      new Entry("VSG", "Velocidad de sedimentación", "4537-7",
          "Erythrocyte sedimentation rate by Westergren method", ReviewStatus.PROPOSED),
      new Entry("COPRO", "Coproparasitario", null, null, null));

  private ClinicCatalog() {}

  private static Entry reviewed(String code, String name, String loinc, String display) {
    return new Entry(code, name, loinc, display, ReviewStatus.REVIEWED);
  }

  public static InMemoryLoincMappingCatalog mappings() {
    return new InMemoryLoincMappingCatalog(ENTRIES.stream().filter(Entry::mapped)
        .map(e -> new LoincMapping(e.local(), e.loinc(), e.loincDisplay(), e.status())).toList());
  }

  /** The first {@code n} tests of the menu; the first 27 all have reviewed mappings. */
  public static List<Entry> firstTests(int n) {
    return ENTRIES.subList(0, n);
  }

  /** A source order, as a clinic system would send it, for the given tests. */
  public static Bundle sourceOrder(List<Entry> tests) {
    Bundle bundle = new Bundle().setType(Bundle.BundleType.COLLECTION);
    Patient patient = new Patient();
    patient.setId("p1");
    patient.addName(new HumanName().setFamily("Synthetic").addGiven("Ana"));
    patient.addIdentifier().setSystem("https://clinic.example.org/mrn").setValue("MRN-0001");
    patient.setGender(AdministrativeGender.FEMALE);
    patient.setBirthDateElement(new DateType("1990-05-17"));
    bundle.addEntry().setResource(patient);
    Practitioner doctor = new Practitioner();
    doctor.setId("d1");
    doctor.addName(new HumanName().setFamily("Doctor").addGiven("Synthetic"));
    bundle.addEntry().setResource(doctor);
    List<Entry> ordered = new ArrayList<>(tests);
    for (int i = 0; i < ordered.size(); i++) {
      ServiceRequest request = new ServiceRequest();
      request.setId("sr" + (i + 1));
      request.getCode().addCoding().setSystem(LOCAL_SYSTEM).setCode(ordered.get(i).code());
      request.setSubject(new Reference("Patient/p1"));
      request.setRequester(new Reference("Practitioner/d1"));
      bundle.addEntry().setResource(request);
    }
    return bundle;
  }
}
