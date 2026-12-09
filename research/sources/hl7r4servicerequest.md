# hl7r4servicerequest
- Full reference: see refs.bib
- Type: primary (HL7 specification, FHIR R4 v4.0.1; page says R5 supersedes it)
- Status: unverified (agent read first ~100k of 173k chars via WebFetch's summarizing model; quotes not verbatim-checked)
- Read by: agent (2026-11-09)
- Access: https://hl7.org/fhir/R4/servicerequest.html

## Key claims
1. Maturity Level 2, Trial Use, page labeled "Mixed Normative and STU".
2. ServiceRequest is "a record of a request for service such as diagnostic investigations, treatments, or operations to be performed"; each resource requests only one procedure, so multiple procedures need multiple linked instances.
3. `requisition` (0..1) is a "Composite ID shared by requests authorized together".
4. `code` has an Example binding to SNOMED CT procedure codes; for laboratory the page notes LOINC is preferred and links a LOINC order-code value set.
5. `specimen` 0..*; lab ask-at-order-entry questions go in `supportingInfo`.

## Relevance
RQ2: one order with many tests = many ServiceRequests grouped by `requisition`; LOINC preferred but not required.

## Caveats
Partial read; page date not visible. R5 (v5.0.0, ML4) keeps the single-procedure rule but makes `code` a CodeableReference (ActivityDefinition/PlanDefinition); R4 Diff not read. A Bundle pattern for orders is NOT in the source; it is our inference.
