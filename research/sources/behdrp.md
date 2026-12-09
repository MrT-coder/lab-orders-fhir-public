# behdrp
- Full reference: see refs.bib
- Type: primary (Belgian eHealth Platform / HL7 Belgium Digital Referral Prescription IG, BeLaboratoryPrescription logical model)
- Status: unverified (partial; summarizing tool; versions disagree: 1.0.0 on the model page, v1.1.1 on the home page)
- Read by: agent (2026-11-09)
- Access: https://www.ehealth.fgov.be/standards/fhir/drp/StructureDefinition-BeLaboratoryPrescription-definitions.html

## Key claims
1. Logical model "describing the model for the prescription laboratory"; "This draft is used in the HL7 Belgian workgroup for laboratory"; "No current official version has been published yet".
2. Required (1..1): prescriptionNumber, prescriber, patient, validityPeriod, serviceRequested, resultReceiver, prescriptionStatus; intendedPerformer 1..*.
3. serviceRequested is a CodeableConcept with no stated code system binding.

## Relevance
RQ1: precedent of a national prescription model for labs.

## Caveats
Does NOT show how patient-carried prescriptions or free lab choice work (not found). Paraphrased by the fetch tool, not verbatim.
