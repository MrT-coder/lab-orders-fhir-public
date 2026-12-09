# lab-orders-fhir

[![DOI](https://zenodo.org/badge/DOI/10.5281/zenodo.25022858.svg)](https://doi.org/10.5281/zenodo.25022858)

Signed, patient-carried laboratory orders with HL7 FHIR R4 and LOINC. A doctor issues an order, the patient carries it as a QR code, and any laboratory can verify it and import it into its own system.

This is an open-science practice project: it runs locally on synthetic data only and is not meant for production. The design and its sources are in [`research/`](research/) (claims ledger, design decisions, paper).

The paper (English and Spanish PDFs) is a preprint on Zenodo: [10.5281/zenodo.25024100](https://doi.org/10.5281/zenodo.25024100). To cite the code, use the Zenodo software archive: [10.5281/zenodo.25022858](https://doi.org/10.5281/zenodo.25022858) for every version, or a version DOI: [10.5281/zenodo.25023220](https://doi.org/10.5281/zenodo.25023220) for v1.1.0 (adds the Spanish version of the paper), [10.5281/zenodo.25022859](https://doi.org/10.5281/zenodo.25022859) for v1.0.0. `CITATION.cff` holds the same metadata.

The doctors' web app (Nuxt SPA: enrolment, new order, signing, QR) is a separate repository: [lab-orders-fhir-web-public](https://github.com/MrT-coder/lab-orders-fhir-web-public). This service is its API.

## Status

Build plan steps 1 to 4 of 6 are done: the order model with LOINC mapping, signing, the SMART Health Link issuer, and the lab receiver.

- `mapping`: a local-to-LOINC catalog with review status. An order is rejected while any test has no mapping or only an unreviewed one, and the error names every offending local code.
- `order`: `IssueLabOrder` turns a source order (Patient, Practitioner, one `ServiceRequest` per test) into a FHIR R4 `document` Bundle: a Composition first as the order sheet, one `ServiceRequest` per test coded with LOINC and the local code, a shared `requisition`, fresh UUID ids and `urn:uuid:` references. `OrderDocumentXml` writes it as compact XML with UTC dates, ready to be signed.

  The source order is one OpenMRS encounter's lab orders as fhir2 returns them (CIEL-coded); no OpenMRS id leaks into the document.
- `signing`: `SignedOrderIssuer` signs the order XML with XAdES and a PDF rendering of it with PAdES; the PDF stamps the SHA-256 of the signed XML. `SigningPort` has a local DSS signer for dev and tests and `FirmaSeguraSigner` for the FirmaSegura API. `OrderVerifier` checks both signatures, the same signer, whole-document coverage and the hash, and warns about SHA-1.
- `shl`: `IssueShl` wraps the signed XML and PDF in an `application/fhir+json` collection Bundle, encrypts it (JWE `dir` + `A256GCM`), stores it under a random 256-bit id and returns the `shlink:/` link (`U` flag, `exp` hint, no patient data) and its QR.
- `web`: a Spring Boot adapter serves each file at `GET /shl/{id}?recipient=...` as `application/jose` and logs every access, including requests Tomcat rejects before the app sees them.

- `receiver`: `ReceiveOrder` opens a link at the lab (`U` flag only), downloads the file as the lab (no redirects, bounded time and size), decrypts it, verifies the XML and PDF signatures and the hash, reads the order from the signed XML only, and writes it to the lab's FHIR store in the shape OpenELIS imports: a `requested` Task owned by the lab and based on every ServiceRequest, UUID ids, `Type/<uuid>` references and an `externalId` on the Patient. An order already received is not written again.

Next: OpenELIS pointed at the lab's FHIR store (step 5), then the evaluation.

## Build and test

Requires Java 17 and Maven 3.9.

```sh
mvn test
```

The tests use synthetic orders and validate the issued document against base FHIR R4 with the HAPI validator. Interop tests are skipped unless their environment is set: two against a real FirmaSegura signer (`FIRMASEGURA_URL`, `FIRMASEGURA_P12`, `FIRMASEGURA_P12_PASSWORD`) and one against a real FHIR store (`LAB_FHIR_URL`).

## Run the whole proof of concept

Needs Docker (with Compose v2) and `openssl`. Synthetic data only.

```sh
echo "LABORDERS_VAULT_PEPPER=$(openssl rand -base64 32)" > .env   # once; Compose reads .env (git-ignored)
docker compose up -d --build
```

The vault pepper has no default: without it Compose refuses to start and names the variable. Keep the same `.env` while the data lives, since a new pepper makes sealed certificates unreadable. If port 5432 is taken, add `LABORDERS_DB_PORT=55432` to `.env`; the other host ports (3000, 18080, 18081, 8090) are fixed. The lab FHIR store needs about 20 s after start-up before it answers.

| Service | URL | What it is |
|---|---|---|
| `spa` | http://localhost:3000 | Doctor web app, built from [lab-orders-fhir-web-public](https://github.com/MrT-coder/lab-orders-fhir-web-public) |
| `issuer` | http://localhost:18080 | Issuing API (Swagger UI at `/swagger-ui/index.html`) |
| `receiver` | http://localhost:18081/receiver | Lab receiver page: scan or paste a link |
| `lab-fhir` | http://localhost:8090/fhir | The lab's FHIR store (HAPI), where received orders land |
| `postgres` | `127.0.0.1:5432` | Doctor accounts and vault (`LABORDERS_DB_PORT` changes the published port) |

A walk through: sign up in the SPA, enrol your own certificate (any PKCS#12, for example with a JDK `keytool -genkeypair -keyalg RSA -storetype PKCS12 -keystore doctor.p12 -dname "CN=Demo Doctor"`) under a vault passphrase, add a patient, create an order, sign it, and paste the `shlink:/` link (or a photo of the QR) on the receiver page. The order appears as a `Task` with `status=requested` in `lab-fhir`, the shape OpenELIS imports.

Signing uses the local demo signer unless the FirmaSegura variables are set (see "Signing provider" and "Transactional signature" below). OpenELIS is not part of this compose: point an OpenELIS install at `lab-fhir` as its remote FHIR source (OpenELIS needs HTTPS for it; see `research/openelis-evidence/`). `SPA_CONTEXT` builds the SPA from a local checkout instead of GitHub. Stop with `docker compose down` (add `-v` to delete the data).

## Run

```sh
mvn spring-boot:run
```

The service listens on port 8080. Settings are in `src/main/resources/application.yaml`:

| Property | Default | Meaning |
|---|---|---|
| `laborders.shl.store-dir` | `./var/shl` | Encrypted SHL files (`<id>.jwe`) and `access.log` |
| `laborders.shl.base-url` | `http://localhost:8080/shl` | Public URL in each link; links must stay within 128 characters |
| `laborders.shl.exp-hint` | `30d` | `exp` written in each link, a staleness hint only (not enforced) |
| `laborders.shl.access-log.max-size` | `10MB` | `access.log` rotates past this size |
| `laborders.shl.access-log.keep` | `5` | Rotated logs kept; the oldest is dropped |

### Database and doctor accounts

The issuer stores doctor accounts in PostgreSQL (schema by Flyway, `src/main/resources/db/migration`). Start the local database before the service; the `receiver` profile needs no database.

```sh
docker compose up -d postgres
mvn spring-boot:run
```

Connection: `LABORDERS_DB_URL` (default `jdbc:postgresql://localhost:5432/laborders`), `LABORDERS_DB_USER` and `LABORDERS_DB_PASSWORD` (default `laborders`). Tests start their own throwaway PostgreSQL with Testcontainers, so Docker must be running for `mvn test`.

| Property | Default | Meaning |
|---|---|---|
| `laborders.api.cors-origins` | `http://localhost:3000` | Origins of browser apps allowed to call `/api/**` (comma separated; env `LABORDERS_CORS_ORIGINS`) |
| `laborders.api.session-ttl` | `12h` | How long a login token stays valid |

Doctor accounts API (JSON; errors are `application/problem+json`):

| Request | Result |
|---|---|
| `POST /api/doctors` `{"fullName", "email", "password"}` | `201` with the doctor; `409` if the email exists (case-insensitive); `400` with `errors` per field (password: at least 12 characters) |
| `POST /api/sessions` `{"email", "password"}` | `201` `{"token", "tokenType": "Bearer", "expiresAt"}`; `401` with one generic message for a wrong email or password |
| `GET /api/me` with `Authorization: Bearer <token>` | `200` with the doctor; `401` if the token is missing, unknown, expired or revoked |
| `DELETE /api/sessions/current` with the bearer token | `204`; the token stops working |

Passwords are stored as Argon2id hashes. The token is 256 random bits (base64url); only its SHA-256 is stored. Neither is ever logged.

### Credential vault

A doctor seals their signing material under a passphrase only they know (D14). Two kinds, both optional: `own-certificate` (a `.p12` and its password) and `transactional-profile` (the data a FirmaSegura transactional request needs). The key is Argon2id(passphrase, random salt) with a server-side pepper, the data is AES-256-GCM with the doctor id and kind as authenticated data, and nothing secret is ever logged or returned. Passphrase: 10 to 128 characters.

The server needs a pepper, with no default; the default profile does not start without it (the `receiver` profile does not need it):

```sh
export LABORDERS_VAULT_PEPPER="$(openssl rand -base64 32)"   # base64, at least 32 bytes; keep it apart from the database
```

Losing or changing the pepper makes every sealed secret unreadable. All calls need `Authorization: Bearer <token>` and act on the signed-in doctor's own vault:

| Call | Effect |
|---|---|
| `PUT /api/me/vault/own-certificate` (multipart: `file` .p12 up to 64 KB, `password`, `passphrase`) | seals it; 201 new, 200 replaced; returns subject and validity only; 400 if the PKCS#12 does not open |
| `PUT /api/me/vault/transactional-profile` (JSON: `identificationNumber`, `fingerCode`, `email`, `cellphoneNumber`, `city`, `address`, `passphrase`) | seals it; returns the last 3 digits of the id only |
| `GET /api/me/vault` | kinds that exist with their metadata, and `locked` / `lockedUntil` |
| `DELETE /api/me/vault/{kind}` | removes it (204, or 404 if there was none) |

There is no endpoint that opens a secret: signing calls `Vault.openOwnCertificate` / `openTransactionalProfile` in the service. Five consecutive wrong passphrases lock a doctor's vault for 15 minutes (`laborders.vault.max-failures`, `laborders.vault.lock-duration`); while locked even the right passphrase is refused (`VaultLockedException`, shown as `423 Locked` by endpoints that use the vault); a success resets the counter.

### Issuing API

The open port (D13): any front end or EMR that sends the order in one of two shapes is a client. The API is described by an OpenAPI document at `/v3/api-docs` (Swagger UI at `/swagger-ui/index.html`), including the bearer scheme. All calls except sign-up and login need `Authorization: Bearer <token>`, and a doctor sees and signs only their own data.

Flow: **create the order, take its signing link, sign, hand over the link and QR.**

1. `POST /api/orders` creates a pending order, with either
   - `Content-Type: application/fhir+json`: a FHIR R4 source Bundle (one Patient, one Practitioner, one ServiceRequest per test with the clinic's local code), as an EMR such as OpenMRS sends it; or
   - `Content-Type: application/json`: `{"patientId", "tests": ["GLU", "HGB"], "note"?}` for our SPA (a stored patient and catalog codes; the signed-in doctor is the requester; `note` stays with the order and is not part of the signed document).

   Both go through the same use case and give the same document. `201` returns the order with `status: PENDING_SIGNATURE`, its tests with LOINC codes, and `signingUrl`, the page where the doctor signs (`laborders.api.signing-url-template`, `{id}` is replaced). A test with no reviewed LOINC mapping gives `422` naming it (`unmapped`, `unreviewed`).
2. `POST /api/orders/{id}/signature` with `{"method": "own-certificate", "passphrase": "<vault passphrase>"}` opens the doctor's sealed certificate, signs, issues the SMART Health Link and returns `{link, qrPngBase64, signedAt, signer}`. `method: "transactional"` is the route below (`501` unless configured). `409` if already signed, `401` for a wrong passphrase (a problem with `code: wrong-passphrase`, no `WWW-Authenticate`, so a client does not mistake it for an expired session), `423` while the vault is locked, `422` when no certificate is enrolled.
3. `GET /api/orders/{id}/qr.png` returns the QR image (`409` until signed); `GET /api/orders/{id}` shows the status and the link; `GET /api/orders` lists the doctor's orders, newest first.

Support calls: `GET /api/catalog` (the clinic's tests, with `orderable` true only for reviewed mappings; the seeded menu is the synthetic one of the evaluation, in table `catalog_tests`), `POST /api/patients` and `GET /api/patients?q=` (the doctor's own patients, searched by name or identifier).

Signing provider (`laborders.signing.provider`, env `LABORDERS_SIGNING_PROVIDER`): `local` (default) signs inside this service with the DSS demo signer, which is not a qualified signature; `firmasegura` calls the FirmaSegura signing API at `laborders.signing.firmasegura.base-url` (env `LABORDERS_FIRMASEGURA_BASE_URL`, no default). The credential read from the vault is cleared after signing; passphrases, `.p12` bytes and passwords are never logged.

### Transactional signature (no certificate of your own)

For a doctor without a certificate, an order is signed with one the provider issues for that order after the doctor proves their identity on the provider's own site ([FirmaSegura](https://firmaseguraec.com) transactional signature; this service only calls its API). Off unless configured; off in the `receiver` profile.

Configuration: `laborders.firmasegura.transactional.base-url` (env `LABORDERS_FIRMASEGURA_TRANSACTIONAL_URL`) and `.token` (env `LABORDERS_FIRMASEGURA_TOKEN`, a secret the provider gives for the integration environment: no default, never logged, never committed). Optional `.manager-base-url` (result service on another base), `.link-lifetime` (default 15m) and `.release-margin` (default 2m). Without both URL and token the route answers `501` and `GET /api/signing-methods` says `transactional: false`. The HTTP client follows no redirects, has timeouts, and sends the token only to the configured bases.

Flow:

1. `GET /api/orders/{id}/signature/transactional/terms` returns `{termsAndConditionsId, content}`: the provider's current terms, fetched at that moment and not stored. `content` is HTML: show it in a sandboxed frame, never as part of your page.
2. `POST /api/orders/{id}/signature` with `{"method": "transactional", "passphrase": "<transactional-profile passphrase>", "termsAndConditionsId": "<id the doctor accepted>"}` opens the sealed profile, registers a request (with a unique reference kept on the order) and answers `202 {status: "AWAITING_VALIDATION", validationLink, expiresAt}`. The doctor opens the link (or `GET .../signature/transactional/validation-qr.png`, the link as a QR for a phone) and completes the identity check there. Errors: `409 terms-not-current` (accept the current terms again), `409 signing-in-progress`, `422 profile-not-enrolled`, `422 provider-rejected` (with the names of the offending `fields`, never their values), `401 wrong-passphrase`, `423` locked vault, `502 signature-provider-unavailable` (provider down, or our token refused).
3. `GET /api/orders/{id}/signature` is the status and the poll (there is no webhook; call it every few seconds): `PENDING`, `AWAITING_VALIDATION` (with the link), `FAILED` or `EXPIRED` (with a `reason`; start a new request), or `SIGNED` (with `link`, `qrPngBase64`, `signedAt`, `signer`, as the own-certificate route answers).

How it ends: while a request waits, each status call may ask the provider for the result. The provider tells "not finished yet" from "certificate already handed over" with the same 403, apart only by its message; the adapter matches the message and any other 403 is treated as a provider failure (502), never guessed. When the result is ready, the PKCS#12 and its password are used once through the same signing path as the own-certificate route (verification, SHL, QR) and cleared; the identity photos in the answer are skipped while the response is streamed, so they are never held, logged or stored. If the certificate was already handed over and we did not sign, or signing fails after it was taken, the certificate cannot be had again: the request is marked `FAILED` and the doctor starts a new one.

One attempt at a time: an order awaiting validation refuses another start (own certificate included) until it is signed, fails, or its release time passes (link lifetime plus margin, default 17 minutes). The first status call after that moves an unanswered request to `EXPIRED`; starting a new request also takes over. Only the status call holding the order's claim asks the provider, so two polls arriving together download and sign once. The database keeps only our reference, the provider's request id, the validation link, the times and a state.

### OpenMRS import

OpenMRS stays unmodified: it only holds a **provider attribute** with the doctor's id in this service. The doctor, signed in to the SPA, imports their own OpenMRS lab orders; the server reads OpenMRS with one service account, so no OpenMRS credential ever reaches the browser and the issuing API gets no new credential.

Setup, once per OpenMRS:

1. Create the provider attribute type (admin UI, *Manage Providers > Provider Attribute Types*, or `POST /ws/rest/v1/providerattributetype`) named **Lab orders doctor id**, datatype free text, 0..1 values. Use another name or its uuid in `laborders.openmrs.provider-attribute-type` if you prefer.
2. For each doctor, an administrator sets that attribute on the doctor's OpenMRS **Provider**, with the doctor id shown in our SPA (*Settings > Your OpenMRS link id*, also `id` in `GET /api/me`).
3. Give this service an OpenMRS account that can read providers, orders and patients (a dedicated service account, not a person's), and set the environment:

| Property | Env | Meaning |
|---|---|---|
| `laborders.openmrs.base-url` | `LABORDERS_OPENMRS_BASE_URL` | OpenMRS web root, e.g. `https://emr.example.org/openmrs`. **Unset = feature off**: the service starts normally and the endpoints answer `404` with `code: openmrs-not-configured`. Always off in the `receiver` profile. |
| `laborders.openmrs.username` / `password` | `LABORDERS_OPENMRS_USERNAME` / `LABORDERS_OPENMRS_PASSWORD` | The service account (HTTP Basic). Required when the base URL is set; never logged. |
| `laborders.openmrs.provider-attribute-type` | `LABORDERS_OPENMRS_PROVIDER_ATTRIBUTE_TYPE` | Name or uuid of the attribute type; default `Lab orders doctor id`. |

API (bearer token, a doctor sees only their own data):

- `GET /api/openmrs/orders`: the doctor's active OpenMRS lab orders, one entry per OpenMRS encounter, each with its patient, date and tests. A test is `matched` when OpenMRS emits a LOINC coding for it (from the CIEL mapping) that is an orderable (reviewed) test of our catalog; otherwise it carries `reason`: `no-loinc` or `not-orderable`. `importedOrderId` is set once imported. `502` when OpenMRS cannot be read.
- `POST /api/openmrs/orders/{openmrsOrderId}/import`: builds the FHIR source Bundle (the patient from OpenMRS, the signed-in doctor as practitioner, our catalog code per matched test) and creates the pending order through the same path as `POST /api/orders`; `201` returns it with `signingUrl`. `404` if the order is not one of the doctor's, `409` (with `orderId`) if already imported (one OpenMRS order per doctor, enforced by a unique index), `422` with `unmatched` (display names, LOINC code, reason) when a test cannot be matched; nothing is created then.

How OpenMRS is read (checked against an OpenMRS 3 reference-application backend): REST `GET /ws/rest/v1/provider?v=custom:(uuid,retired,attributes:(attributeType:(uuid,name),value,voided))` (paged; OpenMRS cannot filter providers by attribute value, so the filter runs here), then fhir2 `GET /ws/fhir2/R4/ServiceRequest?requester=<provider uuid>&_include=ServiceRequest:patient`. fhir2 has no `status` filter, so active orders are kept on this side. Paging links are followed on the configured host only.

Trust assumptions (the import is only as strict as OpenMRS is):

- Whoever can edit OpenMRS provider attributes can bind a doctor id to a provider, and so see that provider's orders and import them as that doctor. Treat editing provider attributes, and the service account itself, as administrator-level trust.
- The attribute type name must stay unique in OpenMRS: a second attribute type with the same name would be matched too.
- Importing is per OpenMRS encounter: tests added to an encounter after it was imported are not imported again.
- With a plain `http://` base URL on a remote host the service account's Basic credentials travel in cleartext; the service logs a warning at startup. Use `https`.

### Lab receiver

```sh
mvn spring-boot:run -Dspring-boot.run.profiles=receiver
```

The receiver page is at `http://localhost:8081/receiver`: scan the patient's QR with the device camera, choose a photo of it, or paste the link. The issuer endpoints are off in this profile. Settings are in `src/main/resources/application-receiver.yaml`:

| Property | Default | Meaning |
|---|---|---|
| `laborders.receiver.lab-name` | `Synthetic Lab` | Sent as the SHL `recipient`; name of the lab Practitioner if it is created |
| `laborders.receiver.owner-id` | a fixed UUID | Lab Practitioner the Task is owned by; set OpenELIS `remote.source.identifier=Practitioner/<owner-id>` |
| `laborders.receiver.fhir-url` | `http://localhost:8090/fhir` | The lab's FHIR store (OpenELIS `remote.source.uri`) |
| `laborders.receiver.download-timeout` | `10s` | Time limit for downloading a link |
| `laborders.receiver.max-file-size` | `5MB` | Largest SHL file accepted |

Scanning runs in the browser (`/lab-receiver/scan.js`): the native `BarcodeDetector` when the browser has one, otherwise the vendored jsQR 1.4.0 decoder (`/lab-receiver/jsQR.js`, Apache-2.0, licence in `jsQR.LICENSE.txt`; no CDN, so the page works offline). A scanned `shlink:/` value goes through the same form as a pasted link. The camera needs a secure context: `http://localhost` works, any other host needs HTTPS (terminate TLS in front of the receiver). Without it, the page tells the user to choose a photo of the QR or paste the link, which work over plain HTTP.

A local store for trying it: `docker run -d --name lab-fhir -p 127.0.0.1:8090:8080 hapiproject/hapi:v7.4.0`. The test `HapiLabFhirStoreInteropTest` runs against it when `LAB_FHIR_URL=http://127.0.0.1:8090/fhir` is set.

## Third-party services

Real signatures in this prototype used the API of [FirmaSegura](https://firmaseguraec.com), an Ecuadorian electronic signature provider: its signing service (XAdES and PAdES) and its transactional signature, documented at [docs.firmaseguraec.com](https://docs.firmaseguraec.com/). This project is not affiliated with FirmaSegura. No credentials are included: the base URLs and the integration token come from the environment, and the default signer is the local demo signer.

## License

Apache License 2.0, see [LICENSE](LICENSE). The vendored jsQR decoder keeps its own Apache-2.0 licence (`jsQR.LICENSE.txt`).
