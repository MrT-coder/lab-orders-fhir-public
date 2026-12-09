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
| 2026-12-09 | OpenELIS Global open source laboratory information system peer-reviewed paper | WebSearch | He et al. 2023 IJMI (Côte d'Ivoire); LIMSWiki; DPG listing | Carded he2023openelis, openelisrepo |
| 2026-12-09 | Ecuador HL7 FHIR laboratorio interoperabilidad artículo | WebSearch | Maxi & Morocho 2022 (CCIS, DOI 10.1007/978-3-030-99170-8_7); UTN Hospital Antonio Ante; ESPOL HL7 v2 thesis | UCuenca page JS-only, UTN PDF 410: owner to read in browser |
| 2026-12-09 | UTPL MEDLAB laboratorio clínico sistema información Loja | WebSearch | UTPL thesis handle 51782 | Carded asqui2023medlab |
| 2026-12-09 | (owner) UCuenca record, MSP Agenda Digital 2023-2027 PDF, Vistazo Reliv article | owner + agent read | maxi2022fhir, msp2023agenda, vistazo2026reliv | Carded |

## Leads to read and verify (not yet cards)

- UTN thesis: https://repositorio.utn.edu.ec/server/api/core/bitstreams/db4d99cb-848f-43c2-90ad-d837fa03c448/content
- UTN article (FHIR lab, Hospital Antonio Ante): https://repositorio.utn.edu.ec/bitstream/123456789/9124/1/ART%C3%8DCULO.pdf
- MSP open data, lab exams: https://datosabiertos.gob.ec/dataset/https-almacenamiento-msp-gob-ec-index-php-s-gwzmgbhe7hfbozz

## 2026-12-09 (paper sources, agent)
- rfc-editor.org RFC 9106, 7516, 7518: read (cards rfc9106, rfc7516, rfc7518).
- ETSI EN 319 132-1 V1.3.1 and EN 319 142-1 V1.2.1 PDFs, clause 1: read (cards etsien31913201, etsien31914201).
- loinc.org /get-started/what-loinc-is/, /, /?p=7444: HTTP 403 to fetchers; exact LOINC definition not obtained (owner to copy from a browser).
- PMC1839638 / PubMed 17238765 (Mamlin et al. 2006, OpenMRS, AMIA 2006:529-533): bot wall; not read (owner to verify in a browser).
- GitHub I-TECH-UW/OpenELIS-Global-2 README: read through a summarizing fetcher; quotes to re-check verbatim; no peer-reviewed OpenELIS paper found.
- openmrs.org/about, GitHub openmrs-module-fhir2: read; no primary statement of ServiceRequest support found.
- WebSearch "Mamlin 2006 Cooking up an open source EMR for developing countries: OpenMRS AMIA Annu Symp Proc"; WebSearch LOINC definition phrase.
