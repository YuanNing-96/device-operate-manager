-- Result and terminal status for capability operations executed by an agent.

ALTER TABLE capability_operations
  ADD COLUMN result JSON NULL AFTER decision_note,
  ADD COLUMN error_text TEXT NULL AFTER result,
  ADD COLUMN finished_at DATETIME(6) NULL AFTER error_text;
