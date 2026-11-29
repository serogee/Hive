-- The most Players that can be in a room at one time. Null means no limit.
ALTER TABLE hive.rooms ADD COLUMN max_players INTEGER;
