-- M3 3.4: review queue. A low-confidence fact is stored as 'pending_review' and stays out of recall,
-- list and answers until approved. A pending replacement records the memory it would supersede; that
-- memory stays current until the replacement is approved.
ALTER TABLE memories
    ADD COLUMN supersedes uuid REFERENCES memories (id) ON DELETE SET NULL;

CREATE INDEX memories_pending_idx
    ON memories (user_id, created_at)
    WHERE status = 'pending_review';
