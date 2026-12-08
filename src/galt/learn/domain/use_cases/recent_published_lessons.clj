(ns galt.learn.domain.use-cases.recent-published-lessons
  (:require
   [galt.learn.domain.lesson-repository :as repo]))

(def ^:private recent-count 5)

(defn- newest-first
  [lessons]
  (sort-by (juxt :publish-at :created-at :id)
           (fn [a b] (compare b a))
           lessons))

(defn recent-published-lessons-use-case
  [{:keys [lesson-repo clock]}]
  (let [now (clock)]
    [:ok (->> (repo/list-lessons lesson-repo {:published-before now})
              newest-first
              (take recent-count)
              (mapv (fn [lesson]
                      (-> (select-keys lesson [:title :slug :summary :thumbnail-key :topics])
                          (update :topics #(vec (or % [])))))))]))
