CREATE TABLE learn_lesson_progress (
  id UUID PRIMARY KEY DEFAULT uuidv7(),
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  lesson_id UUID NOT NULL REFERENCES learn_lessons(id) ON DELETE CASCADE,
  reading_seconds INTEGER NOT NULL DEFAULT 0 CHECK (reading_seconds >= 0),
  completed_at TIMESTAMP,
  created_at TIMESTAMP DEFAULT current_timestamp,
  updated_at TIMESTAMP DEFAULT current_timestamp,
  UNIQUE (user_id, lesson_id)
);
--;;
CREATE TABLE learn_quiz_takes (
  id UUID PRIMARY KEY DEFAULT uuidv7(),
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  lesson_id UUID NOT NULL REFERENCES learn_lessons(id) ON DELETE CASCADE,
  quiz_id UUID NOT NULL REFERENCES learn_quizzes(id) ON DELETE CASCADE,
  started_at TIMESTAMP NOT NULL DEFAULT current_timestamp,
  completed_at TIMESTAMP
);
--;;
CREATE INDEX idx_learn_quiz_takes_user_lesson
  ON learn_quiz_takes (user_id, lesson_id, started_at DESC);
--;;
CREATE TABLE learn_quiz_take_answers (
  id UUID PRIMARY KEY DEFAULT uuidv7(),
  take_id UUID NOT NULL REFERENCES learn_quiz_takes(id) ON DELETE CASCADE,
  question_id UUID NOT NULL REFERENCES learn_quiz_questions(id) ON DELETE CASCADE,
  answer_id UUID NOT NULL REFERENCES learn_quiz_answers(id) ON DELETE CASCADE,
  is_correct BOOLEAN NOT NULL,
  answered_at TIMESTAMP NOT NULL DEFAULT current_timestamp,
  UNIQUE (take_id, question_id)
);
--;;
CREATE TABLE learn_lesson_obj_rewards (
  id UUID PRIMARY KEY DEFAULT uuidv7(),
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  lesson_id UUID NOT NULL REFERENCES learn_lessons(id) ON DELETE CASCADE,
  amount_obj INTEGER NOT NULL CHECK (amount_obj >= 0),
  awarded_at TIMESTAMP NOT NULL DEFAULT current_timestamp,
  UNIQUE (user_id, lesson_id)
);
