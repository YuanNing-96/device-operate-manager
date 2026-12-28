-- Retire the M2 dedicated access-request/ssh-key chain now that authorized
-- keys are handled by the generic capability/resource lifecycle.
-- Pending capability operations keep the previous approval-window semantics.

ALTER TABLE capability_operations
  ADD COLUMN expires_at DATETIME(6) NULL AFTER resource_id;

DROP TABLE IF EXISTS operations;
DROP TABLE IF EXISTS ssh_keys;
DROP TABLE IF EXISTS access_requests;
