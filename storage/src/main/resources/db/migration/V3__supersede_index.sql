-- History walks follow superseded_by backwards ("which versions did this one replace?").
CREATE INDEX memories_superseded_by_idx ON memories (superseded_by) WHERE superseded_by IS NOT NULL;
