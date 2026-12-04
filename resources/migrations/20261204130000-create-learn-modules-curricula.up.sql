CREATE TABLE learn_modules (
  id UUID PRIMARY KEY DEFAULT uuidv7(),
  title TEXT NOT NULL,
  summary TEXT NOT NULL,
  topics TEXT[] NOT NULL DEFAULT '{}',
  content TEXT,
  thumbnail_key TEXT,
  publish_at timestamp,
  created_at timestamp NOT NULL DEFAULT current_timestamp,
  updated_at timestamp NOT NULL DEFAULT current_timestamp
)
--;;
CREATE TABLE learn_module_lessons (
  module_id UUID NOT NULL REFERENCES learn_modules(id) ON DELETE CASCADE,
  lesson_id UUID NOT NULL REFERENCES learn_lessons(id) ON DELETE CASCADE,
  position INTEGER NOT NULL,
  PRIMARY KEY (module_id, lesson_id),
  CONSTRAINT learn_module_lessons_position_key UNIQUE (module_id, position)
)
--;;
CREATE TABLE learn_curricula (
  id UUID PRIMARY KEY DEFAULT uuidv7(),
  title TEXT NOT NULL,
  summary TEXT NOT NULL,
  topics TEXT[] NOT NULL DEFAULT '{}',
  content TEXT,
  thumbnail_key TEXT,
  publish_at timestamp,
  created_at timestamp NOT NULL DEFAULT current_timestamp,
  updated_at timestamp NOT NULL DEFAULT current_timestamp
)
--;;
CREATE TABLE learn_curriculum_modules (
  curriculum_id UUID NOT NULL REFERENCES learn_curricula(id) ON DELETE CASCADE,
  module_id UUID NOT NULL REFERENCES learn_modules(id) ON DELETE CASCADE,
  position INTEGER NOT NULL,
  PRIMARY KEY (curriculum_id, module_id),
  CONSTRAINT learn_curriculum_modules_position_key UNIQUE (curriculum_id, position)
)
