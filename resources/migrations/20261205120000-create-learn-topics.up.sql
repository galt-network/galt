CREATE TABLE IF NOT EXISTS learn_topics (
  id SERIAL PRIMARY KEY,
  name TEXT NOT NULL UNIQUE,
  CONSTRAINT learn_topics_name_lowercase CHECK (name = lower(name)),
  CONSTRAINT learn_topics_name_length CHECK (char_length(name) BETWEEN 1 AND 30)
)
--;;
CREATE TABLE IF NOT EXISTS learn_lesson_topics (
  lesson_id UUID NOT NULL REFERENCES learn_lessons(id) ON DELETE CASCADE,
  topic_id INTEGER NOT NULL REFERENCES learn_topics(id) ON DELETE CASCADE,
  PRIMARY KEY (lesson_id, topic_id)
)
--;;
CREATE TABLE IF NOT EXISTS learn_module_topics (
  module_id UUID NOT NULL REFERENCES learn_modules(id) ON DELETE CASCADE,
  topic_id INTEGER NOT NULL REFERENCES learn_topics(id) ON DELETE CASCADE,
  PRIMARY KEY (module_id, topic_id)
)
--;;
CREATE TABLE IF NOT EXISTS learn_curriculum_topics (
  curriculum_id UUID NOT NULL REFERENCES learn_curricula(id) ON DELETE CASCADE,
  topic_id INTEGER NOT NULL REFERENCES learn_topics(id) ON DELETE CASCADE,
  PRIMARY KEY (curriculum_id, topic_id)
)
--;;
DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM information_schema.columns
             WHERE table_schema = current_schema()
               AND table_name = 'learn_lessons'
               AND column_name = 'topics') THEN
    INSERT INTO learn_topics (name)
    SELECT DISTINCT lower(btrim(t.label))
    FROM learn_lessons
    CROSS JOIN LATERAL unnest(topics) AS t(label)
    WHERE btrim(t.label) <> ''
      AND char_length(lower(btrim(t.label))) <= 30
    ON CONFLICT (name) DO NOTHING;
  END IF;
END
$$
--;;
DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM information_schema.columns
             WHERE table_schema = current_schema()
               AND table_name = 'learn_modules'
               AND column_name = 'topics') THEN
    INSERT INTO learn_topics (name)
    SELECT DISTINCT lower(btrim(t.label))
    FROM learn_modules
    CROSS JOIN LATERAL unnest(topics) AS t(label)
    WHERE btrim(t.label) <> ''
      AND char_length(lower(btrim(t.label))) <= 30
    ON CONFLICT (name) DO NOTHING;
  END IF;
END
$$
--;;
DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM information_schema.columns
             WHERE table_schema = current_schema()
               AND table_name = 'learn_curricula'
               AND column_name = 'topics') THEN
    INSERT INTO learn_topics (name)
    SELECT DISTINCT lower(btrim(t.label))
    FROM learn_curricula
    CROSS JOIN LATERAL unnest(topics) AS t(label)
    WHERE btrim(t.label) <> ''
      AND char_length(lower(btrim(t.label))) <= 30
    ON CONFLICT (name) DO NOTHING;
  END IF;
END
$$
--;;
DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM information_schema.columns
             WHERE table_schema = current_schema()
               AND table_name = 'learn_lessons'
               AND column_name = 'topics') THEN
    INSERT INTO learn_lesson_topics (lesson_id, topic_id)
    SELECT DISTINCT l.id, t.id
    FROM learn_lessons l
    CROSS JOIN LATERAL unnest(l.topics) AS raw(label)
    JOIN learn_topics t ON t.name = lower(btrim(raw.label))
    WHERE btrim(raw.label) <> ''
      AND char_length(lower(btrim(raw.label))) <= 30
    ON CONFLICT DO NOTHING;
  END IF;
END
$$
--;;
DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM information_schema.columns
             WHERE table_schema = current_schema()
               AND table_name = 'learn_modules'
               AND column_name = 'topics') THEN
    INSERT INTO learn_module_topics (module_id, topic_id)
    SELECT DISTINCT m.id, t.id
    FROM learn_modules m
    CROSS JOIN LATERAL unnest(m.topics) AS raw(label)
    JOIN learn_topics t ON t.name = lower(btrim(raw.label))
    WHERE btrim(raw.label) <> ''
      AND char_length(lower(btrim(raw.label))) <= 30
    ON CONFLICT DO NOTHING;
  END IF;
END
$$
--;;
DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM information_schema.columns
             WHERE table_schema = current_schema()
               AND table_name = 'learn_curricula'
               AND column_name = 'topics') THEN
    INSERT INTO learn_curriculum_topics (curriculum_id, topic_id)
    SELECT DISTINCT c.id, t.id
    FROM learn_curricula c
    CROSS JOIN LATERAL unnest(c.topics) AS raw(label)
    JOIN learn_topics t ON t.name = lower(btrim(raw.label))
    WHERE btrim(raw.label) <> ''
      AND char_length(lower(btrim(raw.label))) <= 30
    ON CONFLICT DO NOTHING;
  END IF;
END
$$
--;;
ALTER TABLE learn_lessons DROP COLUMN IF EXISTS topics
--;;
ALTER TABLE learn_modules DROP COLUMN IF EXISTS topics
--;;
ALTER TABLE learn_curricula DROP COLUMN IF EXISTS topics
