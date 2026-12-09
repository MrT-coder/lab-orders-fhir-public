# Evaluation results (build plan step 6)

All runs on 2026-12-08, one local machine (20 CPUs, Java 17), synthetic data only. Raw outputs are in `research/evaluation/2026-12-08/`; the measurements are the tests in `src/test/java/com/jbmllnube/laborders/evaluation/` and can be rerun with `mvn -q test -Dtest='*EvaluationTest'` (JSON goes to `target/evaluation/`).

The order used throughout comes from `ClinicCatalog`, a synthetic menu of 30 common tests of a private clinic. Its LOINC codes were chosen by the author and are not yet checked against loinc.org (owner check pending).

## 1. FHIR conformance

**Method.** Issue orders of 1, 5 and 20 tests, write each as the XML document that gets signed, and validate it with the HAPI instance validator against base FHIR R4. No terminology server is used, so codes are not checked against LOINC itself.

| Tests | Size (bytes) | Errors | Warnings |
|---|---|---|---|
| 1 | 2 729 | 0 | 6 |
| 5 | 7 099 | 0 | 18 |
| 20 | 23 556 | 0 | 63 |

**Result.** No errors at any size. Every warning is one of three kinds: resources without narrative (`dom-6`, a best-practice rule), LOINC codes the validator cannot check without a terminology server, and the clinic's local code system, which is unknown by design.

**Limits.** Validated against base R4 only. No implementation guide profiles exist for this use, and no LOINC validation was done.

## 2. LOINC mapping coverage

**Method.** On the clinic side, count the catalog tests that can be ordered: only reviewed mappings are accepted, and an order with any other test is refused as a whole. On the lab side, match the orderable tests against an export of the live OpenELIS catalog (`openelis-active-tests.csv`). OpenELIS matches a test only by LOINC.

| Side | Result |
|---|---|
| Clinic: orderable (reviewed) | 27 of 30 (90 %) |
| Clinic: proposed, not reviewed | 2 (urinalysis panel, ESR: content or method varies by lab) |
| Clinic: no mapping | 1 (stool ova and parasites) |
| OpenELIS: active tests with LOINC | 23 of 164 (12 distinct codes) |
| Orderable clinic tests OpenELIS imports | 6 of 27 (22 %); 4 of 27 (15 %) in the untouched default catalog |

**Result.** The clinic side is under the clinic's control and reaches 90 % with one review step. The lab side limits the result: the default OpenELIS catalog carries LOINC on few tests. Nine of the 21 missing tests exist in it by name but have no LOINC (creatinine, total and HDL cholesterol, triglycerides, white and red cell counts, platelets, ALT, AST). The rest (for example HbA1c, TSH, PSA) are not in the catalog at all. A lab adopting the scheme has to map its catalog first. Mapping one test from the OpenELIS UI took about 3.7 minutes for a first-time user (`research/openelis-evidence/2026-12-08/`).

**Limits.** The catalog and its mappings are synthetic and built by the author. The name equivalences were judged by the author.

## 3. End-to-end time for an order with 20 tests

**Method, in process.** `TimingEvaluationTest` runs the whole chain: source order → document → XAdES and PAdES signature (local DSS signer) → encrypted SHL → receiver (download, decrypt, verify, map) → write to a HAPI FHIR v7.4.0 store. It does 30 measured runs after 5 warm-up runs. The store is a separate HAPI that the LIS does not poll.

| Stage | Median (ms) | p95 (ms) |
|---|---|---|
| Issue the FHIR document | 1.7 | 4.8 |
| Sign XML and PDF | 85.6 | 113.3 |
| Issue the SHL (encrypt, store) | 27.0 | 35.8 |
| Receive and write to the lab store | 172.7 | 290.9 |
| **Total** | **281.7** | **429.6** |

**Method, live.** The 20-test link was posted to the receiver page, and the time was taken from the lab's FHIR store until OpenELIS (unmodified `develop` image) set the Task to `accepted` (`2026-12-08/live-20-tests/`).

| Event (UTC) | Time | Elapsed |
|---|---|---|
| Link submitted on the receiver page | 19:18:53.414 | 0 |
| Task `requested` in the lab store | 19:18:53.851 | 0.4 s |
| OpenELIS poll picks it up | 19:20:28.065 | 94.7 s |
| Task `accepted` | 19:20:30.296 | 96.9 s |

**Result.** Our chain takes under half a second. Lab-side delivery is dominated by OpenELIS's poll interval (120 s by default), and its processing took 2.2 s. OpenELIS accepted the Task and wrote one electronic order per ServiceRequest: 6 `Entered` (the LOINC codes it knows) and 14 `NonConforming`. It does not reject the whole order, which corrects what D10 expected from reading the code.

**Limits.** Signing used a local signer. Signing with FirmaSegura's signer and a certificate it issued is measured on the doctor flow in section 6. The live run is a single run on one machine, and the poll wait is between 0 and 120 s depending on timing.

## 4. Tamper test

**Method.** A signed 20-test order is issued as a link. The SHL file is then altered as a link holder could (they hold the key, so they can decrypt and re-encrypt), or as someone without the key could, and the receiver opens it.

| Case | Change | Refused | Reason given |
|---|---|---|---|
| X1 | XML: one test replaced (Glucose by PSA) | yes | XML signature not valid; PDF hash differs |
| X2 | XML: patient name changed | yes | XML signature not valid; PDF hash differs |
| X3 | XML: one ServiceRequest removed | yes | XML signature not valid; PDF hash differs |
| X4 | XML: another valid order by the same doctor (PDF kept) | yes | PDF hash differs |
| P1 | PDF: one byte in the signed range changed | yes | PDF signature not valid |
| P2 | PDF: bytes appended after the signature | yes | PDF signature does not cover the whole file |
| P3 | PDF: PDF of another order by the same doctor | yes | PDF hash differs |
| P4 | PDF: same content re-signed by another key | yes | XML and PDF signed by different certificates |
| E1 | Ciphertext changed without the key | yes | Cannot decrypt the SHL file |
| O1 | Outer JSON: patient name changed | no, no effect | The outer wrapper is never read for content |
| S1 | Whole order changed and re-signed by another key | **no** | Verifies; the page shows the other signer |

**Result.** Every change to signed content was refused (9 of 9). One forgery is not detected: an order made and signed entirely by someone else verifies, because the receiver checks that the signature is valid, not whom it belongs to. Only the signer name shown to the lab reveals it. This is the open decision on trust between strangers (issuer registry or directory).

**Limits.** Self-signed test certificates; no revocation or trust-chain check (as stated in the threats and limits).

## 5. Import vs transcription (step count)

**Method.** Count the inputs a lab clerk makes for one order of one new patient with N = 20 single tests (owner choice: step count, no timing). The counts come from the OpenELIS React frontend at commit 4755aec, with a file:line citation per field, read by a sub-agent and spot-checked. They are for default configuration: national ID, sex and birth date required for a patient; requester not required. The running image (newer than 4755aec) was checked for the one behavior the comparison depends on: like 4755aec, its *Enter order* button opens the manual Add Order wizard with `attemptAutoSave=true`, and no code reads that flag, so nothing is saved automatically.

| Flow | Steps | Inputs for N = 20 |
|---|---|---|
| Transcription: Add Order wizard | patient (New tab, national ID, sex, birth date) 4; lab number 1; referring site 1; sample type 1; one checkbox per test N; Next ×3; Submit 1 | **N + 11 = 31** |
| Import, our side: receiver page | paste the link or upload the QR photo 1; *Receive* 1 | 2 |
| Import, OpenELIS side: Electronic Orders page | search 1-2; expand the row 1; lab number 1; *Enter order* 1; Next ×3; Submit 1, with patient, requester, site and tests pre-filled | 8-9 |
| **Import total** | | **10-11, independent of N** |

**Result.** Importing needs about a third of the inputs for 20 tests, and the count does not grow with the number of tests. It also replaces typing (national ID, birth date) and picking 20 tests from a list with confirming pre-filled data, which is where transcription errors come from. In the worst case the pre-fill does not work: the patient is not found, and each test needs its sample type chosen. Then import costs up to 8 + 3 + N = 31, about the same as transcription. Tests whose LOINC the lab does not carry arrive as `NonConforming` (measurement 3), and the clerk has to handle them by hand.

**Limits.** Counts come from code at one commit and default configuration, not from users. Which patient fields OpenELIS pre-fills from a FHIR order depends on backend code that was not read. Clicks to navigate menus are not counted. No error rates were measured.

## 6. Doctor side: steps and time to a signed order

**Method, steps.** Count the inputs a doctor makes in the reference SPA (`lab-orders-fhir-web`), read from its code with a file:line citation per input by a sub-agent, using the same rule as section 5: one field, selection, checkbox or submit counts 1, menu navigation is not counted. N is the number of tests.

| Flow | Inputs | N = 20 |
|---|---|---|
| One-time setup, own certificate: account 4, `.p12` + its password + passphrase twice + save 5 | 9 | 9 |
| One-time setup, transactional profile: ID, fingerprint code, email, mobile, city, address, passphrase twice, save | 9 | 9 |
| Order for an existing patient: patient 1, one checkbox per test N, *Continue* 1 | N + 2 | 22 |
| New patient, when needed: picker row 1, form 5 (7 if the defaults change) | +6 to +8 | |
| Sign, own certificate: passphrase, *Sign order* | 2 | 2 |
| Sign, transactional: method 0-1 (preselected when it is the only route set up), terms, passphrase, *Start*, identity validation at the provider (one external step) | 4 to 5 | 4 to 5 |
| Hand the QR to the patient: print, share, copy or download | 1 | 1 |
| **Own certificate, existing patient** | **N + 5** | **25** |
| **Transactional, existing patient** | **N + 7 to N + 8** | **27 to 28** |
| **OpenMRS import** (order entered in OpenMRS as usual): *Import* 1, then sign and hand over | **4** own, **6 to 7** transactional, independent of N | 4 / 6-7 |

**Method, time.** Live run of the transactional route, against FirmaSegura's integration environment, by the author as the doctor, on one machine (2026-12-08). The signature itself was made by FirmaSegura's signer service (trusting the provider's test CA) with the certificate issued after the identity validation. Three orders of 20 tests (one of 21) for an existing patient. An optional timer in the SPA (`NUXT_PUBLIC_EVALUATION_TIMER=true`) measures from opening *New order* to the signed order, in three phases: *order* (until the order is created), *signing* (until the last *Start* of the identity validation), *wait* (the validation at the provider and the signing on the server, until signed). The server logs the duration of each signing stage. Raw data in `2026-12-08/doctor-flow/`.

| Run | Order (s) | Signing (s) | Wait (s) | Total (s) | Server signing (ms): sign / verify / SHL / total |
|---|---|---|---|---|---|
| 1 | 24.2 | 8.9 | 33.4 | 66.4 | 1664 / 468 / 160 / 2297 (first signing after start-up) |
| 2 | 28.5 | 20.1 | 32.3 | 80.9 | 950 / 51 / 30 / 1037 |
| 3 | 23.0 | 52.8 * | 32.4 | 108.3 | 892 / 43 / 28 / 968 |
| **Median** | **24.2** | **20.1** | **32.4** | **80.9** | **950 / 51 / 30 / 1037** |

\* In run 3 the provider rejected the first face validation (`FACE_VALIDATION_FAILED`); the request ended, the SPA explained it, and the doctor started again on the same order. The signing phase includes that failed attempt.

**Result.** A signed order of 20 tests took the doctor between 66 and 108 s (median 81 s), with no certificate of their own. About 32 s of it is the identity validation at the provider (ID and live photo, then the certificate is issued) and it was steady across runs. Signing on the server took about 1 s, most of it in the signer service. Filling the order took about 24 s for 20 tests. With an own certificate the validation and its wait are not needed: the doctor types the passphrase and the server signs; its time was not measured with FirmaSegura's signer (no test certificate of a recognized CA was available), only with the local signer (section 3, under 0.3 s). During the wait the SPA showed a temporary-error note when a status query failed; the polling went on.

**Limits.** Three runs by one person who knows the system, on one machine and one network; not a user study. The doctor's time to read the provider's terms is part of the signing phase and depends on the reader. The identity validation time depends on the provider and its environment (integration, not production). The own-certificate route was not timed with FirmaSegura's signer. No error rate is measured beyond the one rejected face validation.

## 7. End to end with the real signer

**Method.** One order from section 6 (20 tests, transactional route, signed by FirmaSegura's signer service with the certificate issued after the identity validation) was taken through the lab side on 2026-12-09 (UTC): its link was pasted on the receiver page, the receiver wrote the Task to the lab's FHIR store, and OpenELIS (unmodified `develop` image, same as section 3) picked it up. A second order, of a demo doctor with synthetic data and the local signer, was received from a photo of its QR to exercise that path and to take the screenshots. Raw data in `2026-12-08/live-e2e-real-signer/`; screenshots in `2026-12-08/screenshots/` (demo doctor and synthetic patients only).

| Event (UTC) | Time | Elapsed |
|---|---|---|
| Link submitted on the receiver page | 04:13:06.751 | 0 |
| Task `requested` in the lab store | 04:13:07.590 | 0.8 s |
| Task `accepted` by OpenELIS | 04:14:29.420 | 82.7 s |

**Result.** The whole chain works with a real certificate: doctor's SPA → identity validation and certificate at the provider → FirmaSegura's signer → encrypted SHL → receiver (signature verified: signer from FirmaSegura's test CA,) → lab FHIR store → OpenELIS `accepted`, with one electronic order per test (6 `Entered`, 14 `NonConforming`, as in section 3).

**Findings.**
- OpenELIS rejected the demo order at first: "invalid name format, possibly illegal character" for the patient's first and last name (*María Fernanda Chávez Ortiz*). OpenELIS checks names against a per-site character set (`firstNameCharset`, `lastNameCharset`); the default holds the French accented letters (`àâçéèêëîïôûùüÿñ`) but not `á í ó ú`. The Task stayed `requested` and failed on every poll. After adding those letters to both settings (a lab configuration step) and restarting OpenELIS, the next poll accepted it. A Spanish-speaking lab has to set this before going live.
- The *ID nacional* column of OpenELIS's incoming orders stays empty for our orders, so the clerk cannot find an order by the patient's cédula and searches by name or date instead (section 5 counted 1-2 inputs for the search).
- The issuer's public link base (`laborders.shl.base-url`) must be set to where the service is reachable; its default (`http://localhost:8080/shl`) produced links the lab could not open in this setup. The order above was received with the same key and file under the corrected base.

