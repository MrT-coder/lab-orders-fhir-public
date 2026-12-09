-- Sealed secrets (D14): AES-256-GCM ciphertext under a key derived from the doctor's passphrase with Argon2id and a
-- server-side pepper. Salt, nonce and the KDF parameters are kept per row so the parameters can change later.
-- Only the metadata is readable (certificate subject and validity, last digits of the id number).
CREATE TABLE vault_secrets (
  doctor_id      uuid        NOT NULL REFERENCES doctors (id) ON DELETE CASCADE,
  kind           text        NOT NULL CHECK (kind IN ('OWN_CERTIFICATE', 'TRANSACTIONAL_PROFILE')),
  salt           bytea       NOT NULL,
  nonce          bytea       NOT NULL,
  ciphertext     bytea       NOT NULL,
  kdf_memory_kib integer     NOT NULL,
  kdf_iterations integer     NOT NULL,
  kdf_parallelism integer    NOT NULL,
  metadata       text        NOT NULL,
  updated_at     timestamptz NOT NULL,
  PRIMARY KEY (doctor_id, kind)
);

-- Consecutive wrong passphrases per doctor; a row exists only while there are failures or a lock.
CREATE TABLE vault_lock (
  doctor_id    uuid PRIMARY KEY REFERENCES doctors (id) ON DELETE CASCADE,
  failures     integer     NOT NULL,
  locked_until timestamptz
);
