# Research questions

## Problem

Patients of private-practice doctors in Ecuador often receive paper lab orders that laboratories must re-type into their own systems. This causes transcription effort and errors, and the patient has little freedom to choose a lab. No public evidence was found of a standard digital lab-order exchange for this setting (see `search-log.md`).

## Research questions (draft, to be refined)

1. RQ1: How are lab orders exchanged between private practice and laboratories in Ecuador, and which interoperability standards and regulations apply?
2. RQ2: Can a FHIR-based order using LOINC be imported by laboratories with heterogeneous local catalogs at low mapping effort?
3. RQ3: Which trust and privacy model (stateless external signing, LOPDP special-category data) is defensible for such an order?

## Scope and non-goals

- In scope: design and proof of concept; synthetic data; local Docker deployment.
- Non-goals: production use, legal validation of signatures, clinical validation, SNOMED CT coding.

## Declared limits

- No real doctors or laboratories involved; no empirical adoption data.
- Signature provider API (FirmaSegura) contract and qualified-signature status unverified.
