(ns galt.learn.domain.lesson-repository)

(defprotocol LessonRepository
  (add-lesson [this lesson])
  (find-lesson-by-id [this id])
  (find-lesson-by-slug [this slug])
  (find-lesson-title-by-slug [this slug])
  (update-lesson [this id attrs])
  (delete-lesson [this id])
  (list-lessons [this params])
  (count-lessons [this]))
