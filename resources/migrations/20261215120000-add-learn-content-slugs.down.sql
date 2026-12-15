ALTER TABLE learn_curricula DROP CONSTRAINT IF EXISTS learn_curricula_slug_key
--;;
ALTER TABLE learn_curricula DROP COLUMN IF EXISTS slug
--;;
ALTER TABLE learn_modules DROP CONSTRAINT IF EXISTS learn_modules_slug_key
--;;
ALTER TABLE learn_modules DROP COLUMN IF EXISTS slug
