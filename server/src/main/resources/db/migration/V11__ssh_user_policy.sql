-- Move SSH user information out of the device record and into reported/policy data.
-- The local SSH allowlist lives on the device; the server only stores reported users
-- and an optional per-device SSH blacklist.

ALTER TABLE devices DROP COLUMN ssh_user;

ALTER TABLE devices
  ADD COLUMN ssh_users JSON NULL AFTER ssh_port,
  ADD COLUMN ssh_blocked_users JSON NULL AFTER ssh_users;
