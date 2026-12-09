CREATE TABLE doctors (
  id            uuid PRIMARY KEY,
  full_name     text        NOT NULL,
  -- stored lower-cased by the service, so a plain unique constraint is case-insensitive
  email         text        NOT NULL UNIQUE,
  password_hash text        NOT NULL,
  created_at    timestamptz NOT NULL
);

-- Only the SHA-256 (hex) of the bearer token is stored, never the token.
CREATE TABLE sessions (
  token_hash text        PRIMARY KEY,
  doctor_id  uuid        NOT NULL REFERENCES doctors (id) ON DELETE CASCADE,
  created_at timestamptz NOT NULL,
  expires_at timestamptz NOT NULL
);

CREATE INDEX sessions_doctor_id_idx ON sessions (doctor_id);
