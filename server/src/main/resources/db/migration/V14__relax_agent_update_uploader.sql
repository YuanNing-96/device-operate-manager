-- Agent update uploads are audited by actor id, but tests and system tooling
-- may not have a local users row. Keep the nullable actor reference without a
-- hard foreign key.
ALTER TABLE agent_update_packages DROP FOREIGN KEY fk_agent_update_package_uploader;
