CREATE TABLE learn_quizzes (
  id UUID PRIMARY KEY DEFAULT uuidv7(),
  lesson_id UUID NOT NULL UNIQUE REFERENCES learn_lessons(id) ON DELETE CASCADE,
  disabled BOOLEAN NOT NULL DEFAULT FALSE,
  created_at timestamp NOT NULL DEFAULT current_timestamp,
  updated_at timestamp NOT NULL DEFAULT current_timestamp
)
--;;
CREATE TABLE learn_quiz_questions (
  id UUID PRIMARY KEY DEFAULT uuidv7(),
  quiz_id UUID NOT NULL REFERENCES learn_quizzes(id) ON DELETE CASCADE,
  prompt TEXT NOT NULL,
  position INTEGER NOT NULL,
  created_at timestamp NOT NULL DEFAULT current_timestamp,
  updated_at timestamp NOT NULL DEFAULT current_timestamp,
  CONSTRAINT uq_learn_quiz_questions_position UNIQUE (quiz_id, position) DEFERRABLE INITIALLY DEFERRED
)
--;;
CREATE TABLE learn_quiz_answers (
  id UUID PRIMARY KEY DEFAULT uuidv7(),
  question_id UUID NOT NULL REFERENCES learn_quiz_questions(id) ON DELETE CASCADE,
  body TEXT NOT NULL,
  is_correct BOOLEAN NOT NULL DEFAULT FALSE,
  position INTEGER NOT NULL,
  created_at timestamp NOT NULL DEFAULT current_timestamp,
  updated_at timestamp NOT NULL DEFAULT current_timestamp
)
--;;
CREATE INDEX idx_learn_quiz_answers_question_id
  ON learn_quiz_answers (question_id)
--;;
CREATE UNIQUE INDEX idx_learn_quiz_answers_one_correct
  ON learn_quiz_answers (question_id)
  WHERE is_correct
