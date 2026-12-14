-- Ride details and items count toward the storage quota too: a fixed amount for each row, deleted ones
-- included, plus what it holds. The app sets record_bytes on every write. Plain columns and an UPDATE, so the
-- tables aren't rewritten and the sample blobs aren't copied. Existing totals get the same amount added once.
ALTER TABLE rides ADD COLUMN record_bytes bigint NOT NULL DEFAULT 0;
ALTER TABLE items ADD COLUMN record_bytes bigint NOT NULL DEFAULT 0;
UPDATE rides SET record_bytes = 256 + octet_length(meta::text);
UPDATE items SET record_bytes = 256 + coalesce(octet_length(body_enc), 0);
UPDATE users u SET storage_bytes = storage_bytes
    + coalesce((SELECT sum(r.record_bytes) FROM rides r WHERE r.user_id = u.id), 0)
    + coalesce((SELECT sum(i.record_bytes) FROM items i WHERE i.user_id = u.id), 0);
