-- The signed manifest bytes must survive database round-trips byte-for-byte.
-- MySQL's JSON type normalizes whitespace/key order, so keep the exact
-- canonical JSON text in its own column as the signing/verification input.

ALTER TABLE capability_versions
  ADD COLUMN manifest_canonical LONGTEXT NULL AFTER manifest;
