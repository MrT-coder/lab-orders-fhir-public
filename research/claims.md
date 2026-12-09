# Claims ledger

Nothing goes into the paper unless its row is `verified`.

Status legend:
- `verified`: checked against the original text; the quote below the table is the evidence.
- `verified (reworded)`: the original supports a corrected wording; use the wording in this table, not the old one.
- `secondary`: only a secondary source was read; the primary text is still pending.
- Verification pass 2026-11-26 was done by the agent reading the originals (pages cited are printed page / PDF page).
- Owner decision 2026-11-26: the owner delegated the quote check to the agent ("tu mismo revisa las citas reales"). The parent agent re-read C5, C16, C17, C19, C20 and C21 directly in the originals the same day; all matched.

| ID | Claim | bibkey | Page/section | Status | Used in |
|---|---|---|---|---|---|
| C1 | MSP open data on 2020 exams in MSP establishments is published as counts by province, canton and service; laboratory exams are a single field (`Exa_lab`) with no per-test breakdown, alongside counts for imaging, therapies and isotope studies | msp2022labexams | dictionary MSP_DD_Laboratorio_2020 | verified (reworded; dictionary only, data file link returns HTTP 404) | |
| C2 | No code system (LOINC, SNOMED CT, ICD or other) appears in the MSP lab data dictionary | msp2022labexams | dictionary MSP_DD_Laboratorio_2020 | verified | |
| C3 | Acuerdo Ministerial 00001190 (RO 622, 2012) approves HL7 standards and orders their implementation across the Sistema Nacional de Salud | villegas2019hl7fhir | p.10 / PDF 27 | secondary (thesis confirmed; primary RO text not read; msp2023agenda dates it 2011, see C37) | |
| C4 | In the studied public hospital, the doctor fills a lab request form (patient, doctor, priority, tests) and gives the patient verbal instructions, sometimes written on paper | villegas2019hl7fhir | sec. 4.1.6, p.44 / PDF 61 | verified (reworded) | |
| C5 | The thesis claims semantic interoperability because both facilities use LOINC, but the second facility was simulated by the same application on another server; only results (Observation) are exchanged, not orders | villegas2019hl7fhir | sec. 4.4.2, pp.91-92 / PDF 108-109 | verified (reworded) | |
| C6 | Electronic signature was not adopted: lab staff lacked the Banco Central device (token or file) and it did not work well on Linux Mint PCs | villegas2019hl7fhir | sec. 4.4.1, p.90 / PDF 107; Table 50, p.87 | verified | |
| C7 | The study lists ProcedureRequest among lab resources, but only Observation (results) is exchanged in FHIR; lab orders are not exchanged | villegas2019article | sec. III.B, Tables 2-3, p.4 | verified (reworded) | |
| C8 | The reported 69% FHIR compliance (20 of 29 requirements met) is a self-assessed checklist; the only interoperability test ran against a copy of the same application | villegas2019article; villegas2019hl7fhir | article Table 4, p.5; thesis Table 50, pp.85-87, and p.91 | verified | |
| C9 | A FHIR ServiceRequest requests a single procedure (R4 and R5), so an order with many tests needs several instances | hl7r4servicerequest | R4 12.14.1 / R5 12.18.1 Scope and Usage | verified | |
| C10 | `ServiceRequest.requisition` is a composite ID shared by requests authorized more or less simultaneously by a single author | hl7r4servicerequest | element table, `requisition` | verified | |
| C11 | R4 `ServiceRequest.code` has an example binding to SNOMED CT procedure codes; its description says LOINC is preferred for laboratory | hl7r4servicerequest | element table, `code` | verified | |
| C12 | HL7 Europe Laboratory IG v2.1.0 (STU 2, trial use) defines a lab-order ServiceRequest profile whose `code` binding is only preferred | hl7eu2lab | Terminology Bindings | verified | |
| C13 | The Belgian BeLaboratoryPrescription is a logical model (IG 1.0.0 STU, "Active as of 2025-09-29") whose definition calls itself a draft; `serviceRequested` is a 1..1 CodeableConcept with no binding | behdrp | element 0 and element `serviceRequested` | verified (reworded) | |
| C14 | In a one-tenth sample (884 tests) of 9,027 local-to-LOINC mappings, 36 had at least one axis error and 4 were mapped to unrelated codes | lin2010loinc | abstract | verified | |
| C15 | Across 7 Korean university hospitals, 792 of 962 LOINC codes (82.3%) linked to 162 frequent tests were consistent with the expert reference; only two institutions had SOPs for LOINC mapping | park2025loinc | abstract (Results); Discussion | verified | |
| C16 | HL7 CRMI IG specifies detached JWS signatures over RFC 8785-canonicalized resources (a Bundle or a single resource), with a `#static` variant recommended for CRMI artifacts; a Bundle signature goes in `Provenance.signature` | hl7crmisign | Signature Attachment Methods; Canonicalization Variants | verified (reworded) | |
| C17 | FHIR R5 Digital Signatures (Trial Use, maturity 1) recommends XML or JSON digital signatures with Provenance carrying a detached signature; JSON SHOULD conform to JAdES and XML to XAdES-X-L for long-term signatures | hl7r5signatures | 6.1.2 | verified (reworded) | |
| C18 | A detached JWS assumes the verifier can reconstruct the exact payload | rfc7515 | Appendix F | verified | |
| C19 | Ley 67 art. 14 gives electronic signatures the same validity and legal effects as handwritten ones | ley67 | art. 14 | verified (official-site consolidation) | |
| C20 | Ley 67 art. 15(d) requires that, when the signature is created, the signature creation data be under the signer's exclusive control | ley67 | art. 15(d) | verified (official-site consolidation); risk for the external signing service | |
| C21 | LOPDP art. 25 lists health data as a special category; art. 26(f) allows sensitive-data processing for scientific research with safeguards; art. 32 adds that research on health data requires anonymization or authorization from the Authority | lopdp2021 | arts. 25, 26(f), 32 | verified (reworded) | |
| C22 | LOPDP art. 30 sets confidentiality and technical/organizational-measure duties for health data; art. 31 sets minimum parameters (professional secrecy, prior consent, anonymization or pseudonymization where possible) | lopdp2021 | arts. 30-31 | verified (reworded) | |
| C23 | In FHIR R4 a document is a Bundle of type `document` whose first entry is a Composition (bdl-11), with an identifier (bdl-9) and a timestamp (bdl-10) | hl7r4bundle | Bundle invariants bdl-9, bdl-10, bdl-11 | verified | |
| C24 | FHIR R4 defines a document as an immutable set of resources with a fixed presentation, attested by humans, organizations or devices; the bundle may include Provenance statements and a signature | hl7r4documents | 3.3 Documents, 3.3.1 | verified | |
| C25 | A SMART Health Link carries a manifest URL with at least 256 bits of entropy, a 43-character decryption key, and an optional `exp` that is only a staleness hint; files are JWE with `alg: dir`, `enc: A256GCM` | shlspec | SHLink payload; Encrypting and Decrypting Files | verified | |
| C26 | SHL manifest files are limited to three content types (`application/smart-health-card`, `application/smart-api-access`, `application/fhir+json`); `fhir+json` is not inherently tamper-proof and signatures are not defined by SHL | shlspec | SHLink Manifest File | verified | |
| C27 | The Kill the Clipboard profile (draft, v0.10.2, July 2026) requires the `U` flag and an `exp` that SHOULD be short-lived for sensitive data; its payload is a `collection` Bundle with a Patient and DocumentReferences carrying embedded PDFs | ktc2026 | Introduction; SHLink requirements; PatientSharedBundle | verified | |
| C28 | RFC 9106 makes Argon2id the mandatory Argon2 variant and recommends it when side-channel attacks are a concern | rfc9106 | §1, §4 | verified | |
| C29 | A JWE in compact serialization with direct key agreement (`dir`) uses a shared symmetric key as the content encryption key; A256GCM is AES-GCM with a 256-bit key and a 96-bit IV | rfc7516, rfc7518 | RFC 7516 §2, §7.1; RFC 7518 §4.1, §5.1, §5.3 | verified | |
| C30 | XAdES (ETSI EN 319 132-1) builds on XML digital signatures with qualifying properties; PAdES (ETSI EN 319 142-1) builds on PDF signatures of ISO 32000-1 | etsien31913201, etsien31914201 | clause 1 (Scope) each | verified | |
| C31 | LOINC is the international standard for identifying health observations, measurements and documents; the Regenstrief Institute develops and maintains it | loincstart | Foundational facts | verified | paper §2.2 |
| C32 | OpenMRS is an open-source, collaborative electronic medical record system intended as a foundation for EMR development in developing countries | mamlin2006openmrs | Abstract | verified | paper §1, §3.1 |
| C33 | OpenELIS Global is an open-source laboratory information system whose stated aim includes receiving lab orders from and sending results to other systems | openelisrepo | repository description; README | verified | paper §1, §3.1 |
| C34 | OpenELIS is an open-source electronic LIS in use at more than a hundred laboratories in Côte d'Ivoire (abstract: 106) | he2023openelis | Abstract | verified | paper §3.1 |
| C35 | A 2023 UTPL undergraduate thesis built a FHIR-based prototype module on Odoo for clinical laboratory result reports at the MEDLAB specialty centre, covering the process from the laboratory order to the delivery of the report | asqui2023medlab | Abstract | verified | paper §2 related work |
| C36 | A framework to integrate medical information systems in Ecuador with HL7 and FHIR, built from the national single clinical record and ICD-10 in Spanish; it covers neither laboratory orders nor LOINC | maxi2022fhir | Abstract; pre-print pp.3, 7, 8 | verified | paper §2 related work |
| C37 | MSP states that Ministerial Agreements 1190 and 0009 (2017) support the use of HL7 in all public providers of the national health system | msp2023agenda | PDF p.10 | verified | paper §1 (replaces C3 as the cited source) |
| C38 | The MSP digital health agenda 2023-2027 plans a laboratory information system built on interoperability standards and an electronic signature system for the documents of the clinical record | msp2023agenda | PDF pp.22, 25 | verified | paper §1, §6 |
| C39 | A press report describes a private Ecuadorian platform that connects doctors with pharmacies, insurers and laboratory networks, with no standards or technical details given | vistazo2026reliv | whole article | verified (secondary: what the article reports) | paper abstract, §1, §6, §7 |

## Evidence (verbatim quotes)

- C1/C2: dictionary fields `Provincia`, `Cantón`, `Servicio`, `Exa_lab` ("Número de examenes de laboratorio"), `Ana_patg`, `Rayos X`, `T3 T4`, `Ecografias`, `Tomografias`, ... Description: "compuesta del total examenes de laboratorio realizados en establecimeintos de salud del Ministerio de Salud Pública." Data resource https://almacenamiento.msp.gob.ec/index.php/s/zhOUmwuOzDm0Si3 returned 404 (2026-11-26).
- C3: "Acuerdo Ministerial de Salud Pública 00001190 del Registro Oficial 622, dispuesto en el 2012 [...] aprueba la utilización de los estándares Health Level Seven (HL7), y dispone su implementación en todas las instituciones del Sistema Nacional de Salud."
- C4: "el Médico llena una solicitud de exámenes (datos del paciente, medico, prioridad y exámenes a realizar) y le da indicaciones verbales al paciente, en algunos casos le dan anotando en un papel como se muestra en la figura 12."
- C5: "el mismo aplicativo adaptado en otro servidor que simula ser el aplicativo del Laboratorio Clínico del Centro de Salud de San Pablo"; "se logró una interoperabilidad semántica en virtud que [...] se utiliza el estándar LOINC en ambas instituciones."
- C6: "ninguno de los profesionales del Laboratorio cuenta con el dispositivo (token o archivo), que es emitido por el Banco Central del Ecuador. Además, que no se logra un adecuado funcionamiento con los pc que tienen instalado Linux Mint."
- C7: "El recurso a interoperar será el de observaciones, dentro de este recurso van los resultados de los exámenes clínicos." Table 2 lists "Solicitud Procedimiento | ProcedureRequest".
- C8: "se muestra 20 requerimientos del estándar FHIR que se cumple y 9 que no se cumplen, es decir, que se cumple con un 69 % del estándar."
- C9: "The ServiceRequest resource allows requesting only a single procedure. If a workflow requires requesting multiple procedures simultaneously, this is done using multiple instances of this resource."
- C10: "A shared identifier common to all service requests that were authorized more or less simultaneously by a single author, representing the composite or group identifier."
- C11: binding "Procedure Codes (SNOMED CT)" (Example); "For laboratory, LOINC is (preferred)..."
- C12: binding `lab-orderCodes-eu-lab` 2.1.0, strength preferred: "Instances are encouraged to draw from the specified codes for interoperability purposes but are not required to do so to be considered conformant."
- C13: "This draft is used in the HL7 Belgian workgroup for laboratory."; `serviceRequested` 1..1 CodeableConcept, "What is prescribed".
- C14: "A one tenth sample (884 tests) was manually reviewed [...] there were 4 tests mapped to totally unrelated LOINC codes and there were 36 tests containing at least one error in mapping to the 6 axes of LOINC."
- C15: "We analyzed 962 LOINC codes linked to 162 tests across seven institutions, discovering that 792 (82.3%) of these codes were consistent."; "Only two institutions had established standard operating procedures for LOINC mapping."
- C16: "Both JWS and XML signatures MUST be detached"; canonicalization per RFC 8785; `#static` excludes `Resource.text` and `Resource.meta`; "For CRMI knowledge artifacts, the #static variant is recommended"; "When signing Document Bundle artifacts that may be distributed across servers, the #document variant should be considered."
- C17: "Resources can be signed using the Provenance resource to carry a detached digital signature."; "The JSON Digital-Signature SHOULD conform to JAdES for support of Long Term signatures."
- C18: "This method assumes that the recipient can reconstruct the exact payload used in the JWS."
- C19: "La firma electrónica tendrá igual validez y se le reconocerán los mismos efectos jurídicos que a una firma manuscrita [...]"
- C20: "d) Que al momento de creación de la firma electrónica, los datos con los que se creare se hallen bajo control exclusivo del signatario". Related: a) "Ser individual y estar vinculada exclusivamente a su titular"; e) "Que la firma sea controlada por la persona a quien pertenece."
- C21: art. 32 "[...] podrán ser tratados [...] con fines de investigación científica, siempre que según el caso encuentren anonimizados, o dicho tratamiento sea autorizado por la Autoridad de Protección de Datos Personales, previo informe de la Autoridad Sanitaria Nacional." Art. 25 "c) Datos de salud"; art. 26(f) "El tratamiento es necesario con fines de archivo en interés público, fines de investigación científica o histórica o fines estadísticos [...] establecer medidas adecuadas y específicas".
- C22: art. 30 "[...] estarán sujetas al deber de confidencialidad [...] mediante la aplicación de medidas técnicas organizativas apropiadas."; art. 31 "[...] siempre que sea posible, deberán ser previamente anonimizados o seudonimizados".

- C23: "bdl-11 Rule (base) A document must have a Composition as the first resource"; "bdl-9 [...] A document must have an identifier with a system and a value"; "bdl-10 [...] A document must have a date".
- C24: "A document is an immutable set of resources with a fixed presentation that is authored and/or attested by humans, organizations and devices."; "the bundle may include CSS stylesheets, Provenance statements and a signature."
- C25: manifest URL "SHALL include at least 256 bits of entropy"; key "43 characters, consisting of 32 random bytes base64urlencoded"; exp "Optional. [...] as a hint to help the SHL Receiving Application determine if this QR is stale"; JWE "alg": "dir", "enc": "A256GCM".
- C26: contentType "One of the following values: "application/smart-health-card" or "application/smart-api-access" or "application/fhir+json""; "Note that this format is not inherently tamper-proof, but the content may be include digital signatures or have other verification processes associated with it, which are not defined here."
- C27: "Status: Draft for July 2026 Version: 0.10.2"; "exp 1..1 Required. Expiration timestamp. SHOULD be short-lived for sensitive data."; "Patient Apps SHALL generate SHLinks with the U flag"; payload "Bundle (type: collection)" with "Patient (1..1)" and "DocumentReference (0..*) [...] embedded PDF (base64)".
## Sources read in this pass

- HL7 pages: R4/R5 ServiceRequest (v4.0.1, v5.0.0), hl7.eu ServiceRequest-eu-lab (2.1.0 STU 2), Belgian DRP (1.0.0 STU 1), CRMI artifact-signing (2.0.0 STU 2), R5 signatures (v5.0.0; the R6 ballot page was not read).
- RFC 7515 Appendix F. Lin 2010 abstract via RTI page (PMID 21347018). Park 2025 via Europe PMC full text.
- Villegas thesis and article: UTN PDFs, text extracted locally.
- Ley 67: ARCOTEL-hosted consolidation, last modification 2023-02-07 (https://www.arcotel.gob.ec/wp-content/uploads/2023/11/22_ley_de_comercio_electronico_firmas_y_mensajes_de_datos.pdf).
- LOPDP: Registro Oficial scan via FAOLEX (https://faolex.fao.org/docs/pdf/ecu213345.pdf).
- MSP: CKAN API on datosabiertos.gob.ec; dictionary .xls and metadata .xlsx opened.
- C23-C27 (read 2026-11-26): https://hl7.org/fhir/R4/bundle.html, https://hl7.org/fhir/R4/documents.html, https://docs.smarthealthit.org/smart-health-links/spec/, https://ktc-spec.github.io/.
