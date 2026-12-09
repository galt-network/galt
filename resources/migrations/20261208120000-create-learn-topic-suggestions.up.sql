CREATE TABLE IF NOT EXISTS learn_topic_suggestions (
  id UUID PRIMARY KEY DEFAULT uuidv7(),
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  title TEXT NOT NULL,
  description TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT learn_topic_suggestions_title_length CHECK (char_length(title) BETWEEN 1 AND 120),
  CONSTRAINT learn_topic_suggestions_description_length CHECK (char_length(description) BETWEEN 1 AND 2000)
)
