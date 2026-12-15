ALTER TABLE learn_modules ADD COLUMN slug TEXT
--;;
DO $$
DECLARE
  row_record RECORD;
  base_slug TEXT;
  candidate TEXT;
  suffix INTEGER;
BEGIN
  FOR row_record IN SELECT id, title FROM learn_modules ORDER BY created_at ASC, id ASC LOOP
    base_slug := trim(both '-' from regexp_replace(lower(coalesce(row_record.title, '')), '[^a-z0-9]+', '-', 'g'));
    base_slug := trim(trailing '-' from left(base_slug, 80));
    IF base_slug = '' THEN
      base_slug := 'module';
    END IF;
    candidate := base_slug;
    suffix := 2;
    WHILE candidate = 'admin'
       OR candidate !~ '^[a-z0-9]+(-[a-z0-9]+)*$'
       OR EXISTS (SELECT 1 FROM learn_modules WHERE slug = candidate) LOOP
      candidate := trim(trailing '-' from left(base_slug, 80 - length('-' || suffix))) || '-' || suffix;
      suffix := suffix + 1;
    END LOOP;
    UPDATE learn_modules SET slug = candidate WHERE id = row_record.id;
  END LOOP;
END $$;
--;;
ALTER TABLE learn_modules ALTER COLUMN slug SET NOT NULL
--;;
ALTER TABLE learn_modules ADD CONSTRAINT learn_modules_slug_key UNIQUE (slug)
--;;
ALTER TABLE learn_curricula ADD COLUMN slug TEXT
--;;
DO $$
DECLARE
  row_record RECORD;
  base_slug TEXT;
  candidate TEXT;
  suffix INTEGER;
BEGIN
  FOR row_record IN SELECT id, title FROM learn_curricula ORDER BY created_at ASC, id ASC LOOP
    base_slug := trim(both '-' from regexp_replace(lower(coalesce(row_record.title, '')), '[^a-z0-9]+', '-', 'g'));
    base_slug := trim(trailing '-' from left(base_slug, 80));
    IF base_slug = '' THEN
      base_slug := 'curriculum';
    END IF;
    candidate := base_slug;
    suffix := 2;
    WHILE candidate = 'admin'
       OR candidate !~ '^[a-z0-9]+(-[a-z0-9]+)*$'
       OR EXISTS (SELECT 1 FROM learn_curricula WHERE slug = candidate) LOOP
      candidate := trim(trailing '-' from left(base_slug, 80 - length('-' || suffix))) || '-' || suffix;
      suffix := suffix + 1;
    END LOOP;
    UPDATE learn_curricula SET slug = candidate WHERE id = row_record.id;
  END LOOP;
END $$;
--;;
ALTER TABLE learn_curricula ALTER COLUMN slug SET NOT NULL
--;;
ALTER TABLE learn_curricula ADD CONSTRAINT learn_curricula_slug_key UNIQUE (slug)
