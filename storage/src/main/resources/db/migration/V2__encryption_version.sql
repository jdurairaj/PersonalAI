-- M2: per-record encryption. Each row records which scheme wrote content_enc:
--   0 = plaintext UTF-8 (rows from M1, re-encrypted on first unlock)
--   1 = Tink AEAD AES-256-GCM with the user's data key
ALTER TABLE memories
    ADD COLUMN enc_version smallint NOT NULL DEFAULT 0
    CHECK (enc_version IN (0, 1));

CREATE INDEX memories_plaintext_idx ON memories (user_id) WHERE enc_version = 0;
