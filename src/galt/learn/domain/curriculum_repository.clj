(ns galt.learn.domain.curriculum-repository)

(defprotocol CurriculumRepository
  (add-curriculum [this curriculum module-ids])
  (find-curriculum-by-id [this id])
  (find-curriculum-by-slug [this slug])
  (find-curriculum-title-by-slug [this slug])
  (update-curriculum [this id attrs module-ids])
  (delete-curriculum [this id])
  (list-curricula [this params])
  (count-curricula [this]))
