# hl7crmisign
- Full reference: see refs.bib
- Type: primary (HL7 CRMI IG 2.0.0 STU 2, "Artifact signing", FHIR R4, Universal realm, generated 2026-07-02)
- Status: unverified (full page read via the summarizing tool)
- Read by: agent (2026-11-09)
- Access: https://hl7.org/fhir/uv/crmi/STU2/en/artifact-signing.html

## Key claims
1. "Both JWS and XML signatures MUST be detached"; "Canonicalize according to RFC 8785 (JSON Canonicalization Scheme)".
2. `Provenance.signature` "contains the detached signature of the Bundle"; `data` holds a base64-encoded JWS; Bundle.signature is deprecated ("Applications SHALL use the Provenance-embedded approach").

## Relevance
RQ3: closest HL7 precedent for our signature design (detached JWS over an RFC 8785 Bundle, in Provenance).

## Caveats
Trial-use IG for knowledge artifacts, not clinical orders; cites the FHIR Digital Signatures spec at R6 ballot. Applying it to orders is an extension by analogy.
