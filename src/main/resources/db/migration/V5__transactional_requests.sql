-- A transactional signature request of an order (D14). One order has at most one request at a time; starting a new one
-- overwrites the last (FAILED or EXPIRED). tx_reference is our unique reference for the provider, tx_request_id the
-- provider's id for the request, tx_link where the doctor proves their identity. tx_release_at is when an unanswered
-- request stops holding the order (link expiry plus a margin). No certificate, password, identity data or image is
-- ever stored here.
ALTER TABLE orders
  ADD COLUMN tx_state      text CHECK (tx_state IN ('AWAITING_VALIDATION', 'FAILED', 'EXPIRED')),
  ADD COLUMN tx_reference  text,
  ADD COLUMN tx_request_id text,
  ADD COLUMN tx_link       text,
  ADD COLUMN tx_expires_at timestamptz,
  ADD COLUMN tx_release_at timestamptz,
  ADD COLUMN tx_reason     text;

CREATE UNIQUE INDEX orders_tx_reference_idx ON orders (tx_reference) WHERE tx_reference IS NOT NULL;
