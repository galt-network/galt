(ns galt.learn.adapters.db-lesson-repository
  (:require
    [camel-snake-kebab.core :as csk]
    [galt.core.adapters.db-access :refer [query query-one]]
    [galt.learn.domain.lesson-repository :refer [LessonRepository]]
    [java-time.api :as jt])
  (:import (java.sql Timestamp)))

(defn- ->vector
  [v]
  (cond
    (nil? v) []
    (sequential? v) (vec v)
    :else (vec (.getArray ^java.sql.Array v))))

(defn- row->lesson
  [row]
  (when row
    (-> (into {}
              (map (fn [[k v]]
                     [(keyword (csk/->kebab-case (name k)))
                      (if (instance? Timestamp v) (.toLocalDateTime v) v)]))
              row)
        (update :topics ->vector))))

(defn- lesson->row
  [lesson]
  (-> (select-keys lesson [:title :slug :summary :topics :content :thumbnail-key
                           :video-url :video-key :publish-at :reward-obj])
      (update :topics #(into-array String (or % [])))))

(defrecord DbLessonRepository [db-access]
  LessonRepository
  (add-lesson [_ lesson]
    (->> {:insert-into [:learn_lessons] :values [(lesson->row lesson)] :returning [:*]}
         (query-one db-access ,,,)
         (row->lesson)))

  (find-lesson-by-id [_ id]
    (->> {:select [:*] :from [:learn_lessons] :where [:= :id id]}
         (query-one db-access ,,,)
         (row->lesson)))

  (find-lesson-by-slug [_ slug]
    (->> {:select [:*] :from [:learn_lessons] :where [:= :slug slug]}
         (query-one db-access ,,,)
         (row->lesson)))

  (update-lesson [_ id attrs]
    (->> {:update [:learn_lessons]
          :set (assoc (lesson->row attrs) :updated_at (jt/local-date-time))
          :returning [:*]
          :where [:= :id id]}
         (query-one db-access ,,,)
         (row->lesson)))

  (delete-lesson [_ id]
    (query db-access {:delete-from [:learn_lessons] :where [:= :id id]}))

  (list-lessons [_ {:keys [limit offset] :or {limit 5 offset 0}}]
    (->> {:select [:*] :from [:learn_lessons]
          :order-by [[:created_at :desc]]
          :limit limit :offset offset}
         (query db-access ,,,)
         (map row->lesson)))

  (count-lessons [_]
    (->> {:select [[[:count :*] :count]] :from [:learn_lessons]}
         (query-one db-access ,,,)
         :count)))

(defn new-db-lesson-repository
  [db-access]
  (->DbLessonRepository db-access))
