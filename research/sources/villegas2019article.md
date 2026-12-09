# villegas2019article

- Full reference: see refs.bib
- Type: primary (thesis-derived article by the same author as villegas2019hl7fhir; do not count as independent evidence)
- Status: unverified (agent read all 6 pages; owner has not checked; table layout partly garbled in extraction)
- Read by: agent (2026-11-09)
- Access: https://repositorio.utn.edu.ec/bitstream/123456789/9124/1/ART%C3%8DCULO.pdf

## Key claims (cited by section/table; no page numbers in the text)

1. Single-site case: lab information "no es fácil de acceder por parte de otras áreas, instituciones del MSP o peor de instituciones particulares"; patients must go in person to ask whether tests are run (Sec. II).
2. Only the FHIR Observation resource (results) is exchanged; orders are not modeled in FHIR (the text uses the old name ProcedureRequest; ServiceRequest not used) (Tables 2-3).
3. LOINC is used as Observation.code for exam names in "ambos laboratorios"; no mapping, local catalogs, or import described (Tables 3-4).
4. Security: HTTPS, RBAC, audit, JSON/REST implemented; electronic signature: "No. Se utiliza la firma digitalizada, pero se analizó la aplicabilidad de la firma electrónica no siendo posible en este momento"; patient consent and security labels: not implemented (Sec. III.B, Table 4).
5. Self-assessed compliance: "20 requerimientos del estándar FHIR que se cumple y 9 que no se cumplen, es decir, que se cumple con un 69 % del estándar" (Sec. III.C). A checklist, not an interoperability test.

## Relevance to RQs

- RQ1: confirms the paper-/institution-bound situation and absence of lab-to-lab or private exchange in this case.
- RQ2: orders are not modeled in FHIR; heterogeneous-catalog import is not evidenced (gap our work addresses).
- RQ3: signatures and consent explicitly not implemented.

## Limits or caveats

- Venue and publication year not stated (2019 inferred from PDF metadata); not shown to be peer reviewed.
- Old FHIR version (STU3-era names); stack PHP/CodeIgniter.
- Overlaps with the thesis; treat as the same study.

- 2026-12-09: the old ARTÍCULO.pdf URL returns 410; refs.bib now points to the repository record https://repositorio.utn.edu.ec/handle/123456789/9124 (owner pasted it: same author, title, year, director Pablo Andrés Landeta López, Master en Ingeniería de Software).
