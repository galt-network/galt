ALTER TABLE events ADD COLUMN join_url TEXT
--;;
UPDATE events
SET join_url = 'https://example.com/'
WHERE type = 'online' AND join_url IS NULL
