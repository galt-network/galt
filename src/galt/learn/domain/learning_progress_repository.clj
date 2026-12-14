(ns galt.learn.domain.learning-progress-repository)

(defprotocol LearningProgressRepository
  (find-lesson-progress [this user-id lesson-id])
  (list-user-lesson-progress [this user-id lesson-ids])
  (add-reading-seconds! [this user-id lesson-id delta-seconds max-seconds])
  (complete-lesson! [this user-id lesson-id reward-obj])
  (find-latest-quiz-take [this user-id lesson-id])
  (start-quiz-take! [this user-id lesson-id quiz-id])
  (record-quiz-answer! [this attrs])
  (best-quiz-scores-by-lesson [this user-id lesson-ids])
  (enabled-quiz-question-counts [this lesson-ids]))
