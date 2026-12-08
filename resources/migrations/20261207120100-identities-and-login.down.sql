DROP TABLE sessions
--;;
DROP TABLE login_challenges
--;;
ALTER TABLE users ADD COLUMN pub_key TEXT UNIQUE
--;;
UPDATE users u
SET pub_key = i.pub_key
FROM identities i
WHERE i.user_id = u.id AND i.method = 'lightning'
--;;
DROP TABLE identities
