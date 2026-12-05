ALTER TABLE learn_lessons ADD COLUMN IF NOT EXISTS topics TEXT[] NOT NULL DEFAULT '{}'
--;;
ALTER TABLE learn_modules ADD COLUMN IF NOT EXISTS topics TEXT[] NOT NULL DEFAULT '{}'
--;;
ALTER TABLE learn_curricula ADD COLUMN IF NOT EXISTS topics TEXT[] NOT NULL DEFAULT '{}'
--;;
UPDATE learn_lessons l
SET topics = COALESCE(
  (SELECT array_agg(t.name ORDER BY t.name)
   FROM learn_lesson_topics lt
   JOIN learn_topics t ON t.id = lt.topic_id
   WHERE lt.lesson_id = l.id),
  '{}')
--;;
UPDATE learn_modules m
SET topics = COALESCE(
  (SELECT array_agg(t.name ORDER BY t.name)
   FROM learn_module_topics mt
   JOIN learn_topics t ON t.id = mt.topic_id
   WHERE mt.module_id = m.id),
  '{}')
--;;
UPDATE learn_curricula c
SET topics = COALESCE(
  (SELECT array_agg(t.name ORDER BY t.name)
   FROM learn_curriculum_topics ct
   JOIN learn_topics t ON t.id = ct.topic_id
   WHERE ct.curriculum_id = c.id),
  '{}')
--;;
DROP TABLE IF EXISTS learn_lesson_topics
--;;
DROP TABLE IF EXISTS learn_module_topics
--;;
DROP TABLE IF EXISTS learn_curriculum_topics
--;;
DROP TABLE IF EXISTS learn_topics
