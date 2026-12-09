# hl7r4provenance
- Full reference: see refs.bib
- Type: primary (HL7 FHIR R4 Provenance; plus Signature datatype on the R4 datatypes page, partial)
- Status: unverified
- Read by: agent (2026-11-09)
- Access: https://hl7.org/fhir/R4/provenance.html ; https://hl7.org/fhir/R4/datatypes.html#signature

## Key claims
1. Provenance is Trial Use, maturity 3. `Provenance.signature` 0..*: "A digital signature on the target Reference(s). The signer should match a Provenance.agent."
2. Signature datatype elements: type 1..*, when, who, onBehalfOf, targetFormat, sigFormat, data (base64Binary). `sigFormat` mentions "application/jose for JWS", the only JWS mention in R4.

## Caveats
No canonicalization text in the R4 pages read.
