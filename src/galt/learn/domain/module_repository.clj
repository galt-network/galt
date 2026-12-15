(ns galt.learn.domain.module-repository)

(defprotocol ModuleRepository
  (add-module [this module lesson-ids])
  (find-module-by-id [this id])
  (find-module-by-slug [this slug])
  (find-module-title-by-slug [this slug])
  (update-module [this id attrs lesson-ids])
  (delete-module [this id])
  (list-modules [this params])
  (count-modules [this])
  (module-titles-by-lesson [this lesson-ids]))
