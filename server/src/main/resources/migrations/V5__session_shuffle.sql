-- Whether a room shuffles the order of its questions, and the choices of multiple-choice questions.
ALTER TABLE hive.rooms ADD COLUMN shuffle_questions BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE hive.rooms ADD COLUMN shuffle_choices BOOLEAN NOT NULL DEFAULT FALSE;
