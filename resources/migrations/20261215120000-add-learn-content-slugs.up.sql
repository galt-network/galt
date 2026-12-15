ALTER TABLE learn_modules ADD COLUMN slug TEXT
--;;
ALTER TABLE learn_curricula ADD COLUMN slug TEXT
--;;
DO $$
DECLARE
  row_record RECORD;
  target_table TEXT;
  fallback TEXT;
  base_slug TEXT;
  candidate TEXT;
  suffix INTEGER;
  slug_taken BOOLEAN;
BEGIN
  FOREACH target_table IN ARRAY ARRAY['learn_modules', 'learn_curricula'] LOOP
    fallback := CASE target_table
      WHEN 'learn_modules' THEN 'module'
      ELSE 'curriculum'
    END;
    FOR row_record IN EXECUTE format('SELECT id, title FROM %I ORDER BY created_at ASC, id ASC', target_table) LOOP
      base_slug := trim(both '-' from regexp_replace(lower(coalesce(row_record.title, '')), '[^a-z0-9]+', '-', 'g'));
      base_slug := trim(trailing '-' from left(base_slug, 80));
      IF base_slug = '' THEN
        base_slug := fallback;
      END IF;
      candidate := base_slug;
      suffix := 2;
      LOOP
        EXECUTE format('SELECT EXISTS (SELECT 1 FROM %I WHERE slug = $1)', target_table)
          INTO slug_taken USING candidate;
        EXIT WHEN candidate <> 'admin'
          AND candidate ~ '^[a-z0-9]+(-[a-z0-9]+)*$'
          AND NOT slug_taken;
        candidate := trim(trailing '-' from left(base_slug, 80 - length('-' || suffix))) || '-' || suffix;
        suffix := suffix + 1;
      END LOOP;
      EXECUTE format('UPDATE %I SET slug = $1 WHERE id = $2', target_table)
        USING candidate, row_record.id;
    END LOOP;
    EXECUTE format('ALTER TABLE %I ALTER COLUMN slug SET NOT NULL', target_table);
    EXECUTE format('ALTER TABLE %I ADD CONSTRAINT %I UNIQUE (slug)', target_table, target_table || '_slug_key');
  END LOOP;
END $$;
