ALTER TABLE devices
  ADD COLUMN hardware JSON NULL AFTER os_info,
  ADD COLUMN software JSON NULL AFTER hardware;
