(ns galt.learn.domain.use-cases.recent-published-lessons
  (:require
   [galt.learn.domain.lesson-repository :as repo]
   [galt.learn.domain.ordering :as ordering]))

(def ^:private recent-count 5)

(defn recent-published-lessons-use-case
  [{:keys [lesson-repo clock]}]
  (let [now (clock)]
    [:ok (->> (repo/list-lessons lesson-repo {:published-before now})
              (ordering/newest-first [:publish-at :created-at :id])
              (take recent-count)
              (mapv (fn [lesson]
                      (-> (select-keys lesson [:title :slug :summary :thumbnail-key :topics])
                          (update :topics #(vec (or % [])))))))]))
