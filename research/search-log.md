# Search log

Check here before searching. One row per query.

| Date | Query | Tool/Source | Useful results (bibkey or URL) | Outcome |
|---|---|---|---|---|
| 2026-11-09 | LOINC Ecuador laboratorios clínicos adopción | WebSearch | nubix.cloud LOINC/SNOMED article (vendor, lead only) | No adoption data or mandate found |
| 2026-11-09 | Ecuador MSP LOINC catálogo exámenes laboratorio interoperabilidad HL7 | WebSearch | UTN thesis (Acuerdo Ministerial 00001190); UTN article Hospital Antonio Ante; datosabiertos.gob.ec MSP lab exams | HL7 basis found; no MSP LOINC catalog; leads only, not yet read |
| 2026-11-09 | LOINC international users Ecuador national release | WebSearch | none | Nothing Ecuador-specific |
| 2026-11-09 | HL7 Europe laboratory order ServiceRequest IG; FHIR R4/R5 ServiceRequest and Bundle pages | WebSearch + WebFetch (agent) | hl7r4servicerequest, hl7eu2lab; R5 and Bundle read but not carded | CH LAB-Order IG 404; LabOrderCodesEuVs contents and loinc.org not read |
| 2026-11-09 | Belgian e-prescription FHIR IG lab; local lab code to LOINC mapping accuracy | WebSearch + WebFetch (agent) | behdrp, lin2010loinc, park2025loinc | No patient-carried workflow found; no mapping effort/time data; McDonald JAMIA 2023, PMC8464801 not read |
| 2026-11-09 | FHIR digital signatures JWS Provenance canonicalization; Ley 67 art. 14; LOPDP health data | WebSearch + WebFetch + pdftotext (agent) | hl7r5signatures, hl7r4provenance, hl7crmisign, rfc7515, rfc8785, ley67 (Lexis copy gmtulcan.gob.ec), lopdp2021 (Ediciones Legales copy dspace.espol.edu.ec) | Art. 14 and art. 25 confirmed; official RO texts, RFC 7797, FHIR R6 signature sections, accredited-CA rules not read |

## Leads to read and verify (not yet cards)

- UTN thesis: https://repositorio.utn.edu.ec/server/api/core/bitstreams/db4d99cb-848f-43c2-90ad-d837fa03c448/content
- UTN article (FHIR lab, Hospital Antonio Ante): https://repositorio.utn.edu.ec/bitstream/123456789/9124/1/ART%C3%8DCULO.pdf
- MSP open data, lab exams: https://datosabiertos.gob.ec/dataset/https-almacenamiento-msp-gob-ec-index-php-s-gwzmgbhe7hfbozz
