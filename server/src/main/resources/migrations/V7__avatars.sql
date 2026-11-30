ALTER TABLE hive.accounts ADD COLUMN avatar_json TEXT NULL;
ALTER TABLE hive.rooms ADD COLUMN host_avatar_json TEXT NULL;
ALTER TABLE hive.participants ADD COLUMN avatar_json TEXT NULL;
