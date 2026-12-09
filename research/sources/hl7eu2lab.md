# hl7eu2lab
- Full reference: see refs.bib
- Type: primary (HL7 Europe Laboratory Report IG, profile ServiceRequest: Laboratory Order, v2.1.0 STU 2, FHIR R4)
- Status: unverified (partial read via summarizing tool; search results disagreed on current version 0.1.1 vs 2.0.0 vs 2.1.0)
- Read by: agent (2026-11-09)
- Access: https://hl7.eu/fhir/laboratory/StructureDefinition-ServiceRequest-eu-lab.html

## Key claims
1. "defines how to represent laboratory orders with the FHIR ServiceRequest resource", including ask-at-order-entry questions and prior results via `supportingInfo`.
2. `code` has a "Laboratory Order (preferred)" binding (value set name LabOrderCodesEuVs, from a snippet): preferred, not required, so labs are not forced to a code set. Value set contents NOT read.
3. identifier 1..*, intent 1..1, requisition 0..1, specimen 0..*; order (ServiceRequest) and result (DiagnosticReport) are separate profiles.

## Relevance
RQ2: closest European precedent for a FHIR lab-order profile; binding strength is consistent with the heterogeneous-catalog problem.

## Caveats
A snippet mentions an extension to request an accredited lab (NOT verified). The CH LAB-Order IG (build.fhir.org/ig/hl7ch/ch-lab-order) returned 404 and was not read.
