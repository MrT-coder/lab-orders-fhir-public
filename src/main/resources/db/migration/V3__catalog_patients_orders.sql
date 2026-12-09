-- The clinic's test menu: local code, name and the LOINC mapping with its review status. Only REVIEWED mappings can be
-- ordered; a test with no mapping has NULL LOINC columns and a NULL status. position keeps the menu order.
CREATE TABLE catalog_tests (
  local_system   text    NOT NULL,
  local_code     text    NOT NULL,
  name           text    NOT NULL,
  loinc_code     text,
  loinc_display  text,
  review_status  text    CHECK (review_status IN ('PROPOSED', 'REVIEWED')),
  position       integer NOT NULL,
  PRIMARY KEY (local_system, local_code),
  CHECK ((loinc_code IS NULL) = (loinc_display IS NULL) AND (loinc_code IS NULL) = (review_status IS NULL))
);

-- Synthetic menu of the evaluation (same 30 entries as the test fixture ClinicCatalog); a real clinic replaces it.
INSERT INTO catalog_tests (local_system, local_code, name, loinc_code, loinc_display, review_status, position) VALUES
  ('urn:example:clinic-tests', 'GLU', 'Glucosa', '2345-7', 'Glucose [Mass/volume] in Serum or Plasma', 'REVIEWED', 1),
  ('urn:example:clinic-tests', 'HGB', 'Hemoglobina', '718-7', 'Hemoglobin [Mass/volume] in Blood', 'REVIEWED', 2),
  ('urn:example:clinic-tests', 'HCT', 'Hematocrito', '4544-3', 'Hematocrit [Volume Fraction] of Blood by Automated count', 'REVIEWED', 3),
  ('urn:example:clinic-tests', 'WBC', 'Leucocitos', '6690-2', 'Leukocytes [#/volume] in Blood by Automated count', 'REVIEWED', 4),
  ('urn:example:clinic-tests', 'PLT', 'Plaquetas', '777-3', 'Platelets [#/volume] in Blood by Automated count', 'REVIEWED', 5),
  ('urn:example:clinic-tests', 'RBC', 'Eritrocitos', '789-8', 'Erythrocytes [#/volume] in Blood by Automated count', 'REVIEWED', 6),
  ('urn:example:clinic-tests', 'LYMP', 'Linfocitos %', '736-9', 'Lymphocytes/100 leukocytes in Blood by Automated count', 'REVIEWED', 7),
  ('urn:example:clinic-tests', 'LYMA', 'Linfocitos absolutos', '731-0', 'Lymphocytes [#/volume] in Blood by Automated count', 'REVIEWED', 8),
  ('urn:example:clinic-tests', 'MONP', 'Monocitos %', '5905-5', 'Monocytes/100 leukocytes in Blood by Automated count', 'REVIEWED', 9),
  ('urn:example:clinic-tests', 'MONA', 'Monocitos absolutos', '742-7', 'Monocytes [#/volume] in Blood by Automated count', 'REVIEWED', 10),
  ('urn:example:clinic-tests', 'CREA', 'Creatinina', '2160-0', 'Creatinine [Mass/volume] in Serum or Plasma', 'REVIEWED', 11),
  ('urn:example:clinic-tests', 'BUN', 'Nitrógeno ureico', '3094-0', 'Urea nitrogen [Mass/volume] in Serum or Plasma', 'REVIEWED', 12),
  ('urn:example:clinic-tests', 'URIC', 'Ácido úrico', '3084-1', 'Urate [Mass/volume] in Serum or Plasma', 'REVIEWED', 13),
  ('urn:example:clinic-tests', 'CHOL', 'Colesterol total', '2093-3', 'Cholesterol [Mass/volume] in Serum or Plasma', 'REVIEWED', 14),
  ('urn:example:clinic-tests', 'TRIG', 'Triglicéridos', '2571-8', 'Triglyceride [Mass/volume] in Serum or Plasma', 'REVIEWED', 15),
  ('urn:example:clinic-tests', 'HDL', 'Colesterol HDL', '2085-9', 'Cholesterol in HDL [Mass/volume] in Serum or Plasma', 'REVIEWED', 16),
  ('urn:example:clinic-tests', 'LDL', 'Colesterol LDL calculado', '13457-7', 'Cholesterol in LDL [Mass/volume] in Serum or Plasma by calculation', 'REVIEWED', 17),
  ('urn:example:clinic-tests', 'HBA1C', 'Hemoglobina glicosilada', '4548-4', 'Hemoglobin A1c/Hemoglobin.total in Blood', 'REVIEWED', 18),
  ('urn:example:clinic-tests', 'TSH', 'TSH', '3016-3', 'Thyrotropin [Units/volume] in Serum or Plasma', 'REVIEWED', 19),
  ('urn:example:clinic-tests', 'FT4', 'T4 libre', '3024-7', 'Thyroxine (T4) free [Mass/volume] in Serum or Plasma', 'REVIEWED', 20),
  ('urn:example:clinic-tests', 'ALT', 'TGP (ALT)', '1742-6', 'Alanine aminotransferase [Enzymatic activity/volume] in Serum or Plasma', 'REVIEWED', 21),
  ('urn:example:clinic-tests', 'AST', 'TGO (AST)', '1920-8', 'Aspartate aminotransferase [Enzymatic activity/volume] in Serum or Plasma', 'REVIEWED', 22),
  ('urn:example:clinic-tests', 'ALP', 'Fosfatasa alcalina', '6768-6', 'Alkaline phosphatase [Enzymatic activity/volume] in Serum or Plasma', 'REVIEWED', 23),
  ('urn:example:clinic-tests', 'TBIL', 'Bilirrubina total', '1975-2', 'Bilirubin.total [Mass/volume] in Serum or Plasma', 'REVIEWED', 24),
  ('urn:example:clinic-tests', 'NA', 'Sodio', '2951-2', 'Sodium [Moles/volume] in Serum or Plasma', 'REVIEWED', 25),
  ('urn:example:clinic-tests', 'K', 'Potasio', '2823-3', 'Potassium [Moles/volume] in Serum or Plasma', 'REVIEWED', 26),
  ('urn:example:clinic-tests', 'PSA', 'Antígeno prostático específico', '2857-1', 'Prostate specific Ag [Mass/volume] in Serum or Plasma', 'REVIEWED', 27),
  ('urn:example:clinic-tests', 'EMO', 'Elemental y microscópico de orina', '24357-6', 'Urinalysis macro (dipstick) panel - Urine', 'PROPOSED', 28),
  ('urn:example:clinic-tests', 'VSG', 'Velocidad de sedimentación', '4537-7', 'Erythrocyte sedimentation rate by Westergren method', 'PROPOSED', 29),
  ('urn:example:clinic-tests', 'COPRO', 'Coproparasitario', NULL, NULL, NULL, 30);

CREATE TABLE patients (
  id                uuid        PRIMARY KEY,
  doctor_id         uuid        NOT NULL REFERENCES doctors (id) ON DELETE CASCADE,
  given_name        text        NOT NULL,
  family_name       text        NOT NULL,
  identifier_system text        NOT NULL,
  identifier_value  text        NOT NULL,
  gender            text        NOT NULL CHECK (gender IN ('male', 'female', 'other', 'unknown')),
  birth_date        date        NOT NULL,
  created_at        timestamptz NOT NULL,
  UNIQUE (doctor_id, identifier_system, identifier_value)
);

-- An order waits for the doctor's signature (PENDING_SIGNATURE) and is SIGNED once the SHL exists. document_xml is the
-- unsigned order document; the signed bytes live only in the encrypted SHL file. shl_link is the doctor's own link
-- (it holds the file key), shown again on request; it is a bearer secret and is never logged.
CREATE TABLE orders (
  id                 uuid        PRIMARY KEY,
  doctor_id          uuid        NOT NULL REFERENCES doctors (id) ON DELETE CASCADE,
  status             text        NOT NULL CHECK (status IN ('PENDING_SIGNATURE', 'SIGNED')),
  document_xml       text        NOT NULL,
  patient_id         uuid        REFERENCES patients (id) ON DELETE SET NULL,
  patient_name       text        NOT NULL,
  patient_identifier text,
  patient_birth_date date,
  note               text,
  created_at         timestamptz NOT NULL,
  shl_id             text,
  shl_link           text,
  shl_exp            timestamptz,
  shl_qr_png         bytea,
  signed_at          timestamptz,
  signer_subject     text,
  signing_claimed_at timestamptz
);

CREATE INDEX orders_doctor_created_idx ON orders (doctor_id, created_at DESC);

CREATE TABLE order_tests (
  order_id      uuid    NOT NULL REFERENCES orders (id) ON DELETE CASCADE,
  position      integer NOT NULL,
  local_system  text    NOT NULL,
  local_code    text    NOT NULL,
  loinc_code    text    NOT NULL,
  loinc_display text    NOT NULL,
  PRIMARY KEY (order_id, position)
);
