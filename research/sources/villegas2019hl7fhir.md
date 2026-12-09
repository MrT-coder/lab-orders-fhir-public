# villegas2019hl7fhir

- Full reference: see refs.bib
- Type: primary (master's thesis, not peer reviewed)
- Status: unverified (agent read targeted sections only, ~keyword-driven; owner has not checked; quotes are from a re-encoded text extraction, check against the PDF)
- Read by: agent (2026-11-09)
- Access: https://repositorio.utn.edu.ec/server/api/core/bitstreams/db4d99cb-848f-43c2-90ad-d837fa03c448/content (123-page PDF, 2019, UTN Ibarra)

## Key claims (page numbers are the thesis's own numbering, approximate)

1. Cites Acuerdo Ministerial 00001190 (Registro Oficial 622, 2012) as the basis for HL7 use across the Sistema Nacional de Salud: "aprueba la utilización de los estándares Health Level Seven (HL7), y dispone su implementación en todas las instituciones del Sistema Nacional de Salud" (Cap. I ~p. 10; sec. 2.3). It does not mention FHIR specifically or any lab-order rule.
2. As-is flow in the case hospital is paper-based: the doctor "genera una solicitud de exámenes clínicos (los realizados en el laboratorio local y los que tiene que realizar en otro laboratorio) e informa al paciente" (sec. 4.1, ~p. 40-46). Public hospital only; no private practice.
3. States there are "muy pocos resultados" on HL7-FHIR in clinical laboratories (Cap. II).
4. Semantic interoperability between two public facilities was achieved because both use LOINC: "se utiliza el estándar LOINC en ambas instituciones" (~p. 91-92). Exchanges results (Observation), not orders (ServiceRequest not seen). Does not show interoperability across heterogeneous catalogs.
5. Electronic signature was not used: "ninguno de los profesionales del Laboratorio cuenta con el dispositivo (token o archivo), que es emitido por el Banco Central del Ecuador. Además, que no se logra un adecuado funcionamiento con los pc que tienen instalado Linux Mint" (~p. 91); annex 7.3 (~p. 104) tested Intisign 2.0 and JSignPdf 1.6.4 with a BCE token (worked on Windows 10, problems on Linux Mint 17.3); other hospitals used a digitized signature due to token cost.
6. LOPDP not covered (predates the law); privacy handled via MSP confidentiality rules.

## Relevance to RQs

- RQ1: legal basis (HL7, 2012) and paper-based order flow evidence.
- RQ2: LOINC works when both sides already use it; leaves the heterogeneous-catalog case open (our contribution).
- RQ3: practical barrier to signatures in 2019 (token availability, Linux support) supports the choice of an external signing service.

## Limits or caveats

- 2019 thesis, one regional university, one public hospital, results exchange only.
- Chapters 2.2.x and user-story sections not read; FHIR chapter claims unverified.
- Signature findings may be outdated.
