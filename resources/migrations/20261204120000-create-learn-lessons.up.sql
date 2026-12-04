CREATE TABLE learn_lessons (
  id UUID PRIMARY KEY DEFAULT uuidv7(),
  title TEXT NOT NULL,
  slug TEXT NOT NULL UNIQUE,
  summary TEXT,
  topics TEXT[] NOT NULL DEFAULT '{}',
  content TEXT,
  thumbnail_key TEXT,
  video_url TEXT,
  video_key TEXT,
  publish_at timestamp,
  reward_obj INTEGER NOT NULL DEFAULT 0 CHECK (reward_obj >= 0),
  created_at timestamp DEFAULT current_timestamp,
  updated_at timestamp DEFAULT current_timestamp
)
