(ns galt.learn.domain.curriculum-repository)

(defprotocol CurriculumRepository
  (add-curriculum [this curriculum module-ids])
  (find-curriculum-by-id [this id])
  (update-curriculum [this id attrs module-ids])
  (delete-curriculum [this id])
  (list-curricula [this params])
  (count-curricula [this]))
