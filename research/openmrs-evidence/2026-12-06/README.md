# OpenMRS fhir2 order shape, 2026-12-06

Server: OpenMRS Ref App 3.8.0, core 2.8.10, fhir2-omod 4.3.0, local SDK server, demo data.
FHIR base: `http://localhost:8080/openmrs/ws/fhir2/R4`. Responses saved as returned (re-indented only).

| File | Request |
|---|---|
| `sr-sample.json` | `GET /ServiceRequest?_count=3` (demo data) |
| `task-sample.json` | `GET /Task?_count=3` (demo data) |
| `o3-sr.json` | `GET /ServiceRequest?patient=aed8fd3f-9efc-4884-a823-606209f58093&_lastUpdated=ge2026-12-06T18:58:00-05:00&_count=100` |
| `o3-encounter-include.json` | `GET /ServiceRequest?encounter=e6875b0e-fd05-47c0-a0bc-45594e0fc9f9&_include=ServiceRequest:patient&_include=ServiceRequest:requester` |
| `o3-rest-and-task.txt` | `GET /ws/rest/v1/order/<uuid>?v=custom:(orderNumber,accessionNumber,urgency,dateActivated,encounter:(uuid))` and `GET /Task?based-on=ServiceRequest/<uuid>` for each new order |

The O3 order: patient Betty Williams (100000Y), Outpatient Clinic, Facility Visit, three lab tests
(Albumin, Acid phosphatase, Antibiotic susceptibility), Reference number `REQ-001` on each, priority Routine.

Observations (not yet checked against the FHIR spec or fhir2 source):

1. No `ServiceRequest.requisition`; the tests share only `encounter`.
2. `accessionNumber` (`REQ-001`) is stored (REST) but appears nowhere in the FHIR ServiceRequest.
3. `urgency` (ROUTINE) is not mapped to `ServiceRequest.priority`.
4. No Task is created for orders placed in O3.
5. SNOMED CT system is sent as `http://snomed.info/sct/` (trailing slash).
6. Demo `Task.basedOn.reference` is a bare id (`2399b3f0-...`), not `ServiceRequest/<id>`.
7. Dates carry the server offset (`-05:00`); there is no `authoredOn`, only `occurrencePeriod.start`.
