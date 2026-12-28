-- Rename the DSH credential and actor naming from machine to DSH.
-- Existing credentials keep working: the server still accepts legacy dom_m_ tokens.

RENAME TABLE machine_identities TO dsh_tokens;

ALTER TABLE dsh_tokens RENAME INDEX uk_machine_identities_token TO uk_dsh_tokens_token;
ALTER TABLE dsh_tokens DROP FOREIGN KEY fk_machine_identities_creator;
ALTER TABLE dsh_tokens RENAME INDEX fk_machine_identities_creator TO idx_dsh_tokens_creator;
ALTER TABLE dsh_tokens ADD CONSTRAINT fk_dsh_tokens_creator FOREIGN KEY (created_by) REFERENCES users (id);

UPDATE capability_operations SET requester_type = 'dsh' WHERE requester_type = 'machine';
UPDATE capability_consents SET subject_type = 'dsh' WHERE subject_type = 'machine';
UPDATE capability_resources SET owner_type = 'dsh' WHERE owner_type = 'machine';
UPDATE capability_resources SET revoke_reason = 'dsh' WHERE revoke_reason = 'machine';

UPDATE audit_logs SET actor_type = 'dsh' WHERE actor_type = 'machine';
UPDATE audit_logs SET action = REPLACE(action, 'machine_identity', 'dsh_token')
WHERE action LIKE 'machine_identity.%';
UPDATE audit_logs SET target_type = 'dsh_token' WHERE target_type = 'machine_identity';
