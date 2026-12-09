# Candidate OpenMRS reports, checked 2026-12-06

Checked against the FHIR R4 spec, fhir2 source (tag 4.3.0 and master as of 2026-12-03),
the content package source, and Jira (JQL text searches). Server: Ref App 3.8.0, fhir2 4.3.0.

| # | Observation | Verdict | Where it comes from |
|---|---|---|---|
| A | SNOMED CT system sent as `http://snomed.info/sct/` | **Reported**: O3-6448 (open) | `openmrs-content-referenceapplication`, `configuration/backend_configuration/fhirconceptsources/fhirconceptsources.csv` (unchanged on main since "Initial version", 2024-12-09) |
| B | `Task?based-on=<id>` without a type ignores the filter | **Reported, closed as intended**: FM2-716 | fhir2 `FhirTaskDaoImpl.validReferenceParam` (master) |
| C | `urgency` not mapped to `ServiceRequest.priority` | Already fixed | FM2-706, closed, fix version 4.4.0 (not released; 4.3.0 is the latest tag) |
| D | Demo `Task.basedOn.reference` is a bare id | Do not report | `referencedemodata` 2.7.0 `DemoOrderGenerator` writes it; FM2-700 (4.3.0) made search tolerate that stored shape on purpose |
| E | `accessionNumber` not in FHIR | Feature request at most | Not mapped anywhere in fhir2; no Jira found. Not a bug: FHIR has no field it must go to |

Status update 2026-12-09: A was filed as O3-6448 (open, "Needs Assessment"). B was filed as FM2-716;
maintainers closed it on 2026-12-09 as intended behaviour: `Type/id` is the supported form for
reference searches, so a bare id is not a supported input. Both were announced in
https://talk.openmrs.org/t/50692. B is kept below as a record of the observation, not as an open defect.

## A. SNOMED CT system URI has a trailing slash

FHIR R4 (`terminologies-systems.html`) gives the SNOMED CT URI as `http://snomed.info/sct`.

Evidence on server1:

```
GET /ServiceRequest?code=http://snomed.info/sct|431073009&_summary=count   -> total 0
GET /ServiceRequest?code=http://snomed.info/sct/|431073009&_summary=count  -> total 1
```

So a client that uses the standard URI cannot find SNOMED-coded data, and every `Coding` it reads
carries a system that standard tools will not recognise.

## B. `based-on` with a bare id returns every Task

FHIR search (R4 `search.html`, reference parameters) allows `[parameter]=[id]`.

```
GET /Task?based-on=ServiceRequest/00000000-0000-0000-0000-000000000000&_summary=count -> total 0
GET /Task?based-on=00000000-0000-0000-0000-000000000000&_summary=count                -> total 335 (all Tasks)
GET /Task?based-on=2399b3f0-50fb-492e-9687-b1d7d787da0e&_summary=count                -> total 335 (expected 1)
```

Cause (master): `validReferenceParam` requires `getResourceType() != null`; when it is null,
`handleReference` returns `Optional.empty()` and the parameter is dropped instead of filtering.
Expected: filter by id (any type), or reject the parameter with 400. Never return everything.
Related but different: FM2-700 (searching with a typed reference against bare stored ids).
