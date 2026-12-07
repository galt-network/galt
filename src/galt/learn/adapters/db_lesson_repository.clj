(ns galt.learn.adapters.db-lesson-repository
  (:require
    [camel-snake-kebab.core :as csk]
    [galt.core.adapters.db-access :refer [query query-one in-transaction]]
    [galt.learn.adapters.topic-links :as topic-links]
    [galt.learn.domain.lesson-repository :refer [LessonRepository]]
    [java-time.api :as jt])
  (:import (java.sql Timestamp)))

(defn- row->lesson
  [row]
  (when row
    (-> (into {}
              (map (fn [[k v]]
                     [(keyword (csk/->kebab-case (name k)))
                      (if (instance? Timestamp v) (.toLocalDateTime v) v)]))
              row))))

(def ^:private update-columns
  [:title :slug :summary :content :thumbnail-key
   :video-url :video-key :publish-at :reward-obj])

(defn- update-row
  [attrs]
  (select-keys attrs update-columns))

(defn- insert-row
  [lesson]
  (cond-> (update-row lesson)
    (:id lesson) (assoc :id (:id lesson))))

(defrecord DbLessonRepository [db-access]
  LessonRepository
  (add-lesson [_ lesson]
    (in-transaction
     db-access
     (fn [q]
       (let [row (-> (q {:insert-into [:learn_lessons]
                         :values [(insert-row lesson)]
                         :returning [:*]})
                     first
                     row->lesson)]
         (topic-links/save-topic-links! q :lesson (:id row) (:topics lesson))
         (topic-links/with-topics q :lesson row)))))

  (find-lesson-by-id [_ id]
    (when-let [lesson (-> (query-one db-access {:select [:*] :from [:learn_lessons] :where [:= :id id]})
                          row->lesson)]
      (topic-links/with-topics (partial query db-access) :lesson lesson)))

  (find-lesson-by-slug [_ slug]
    (when-let [lesson (-> (query-one db-access {:select [:*] :from [:learn_lessons] :where [:= :slug slug]})
                          row->lesson)]
      (topic-links/with-topics (partial query db-access) :lesson lesson)))

  (find-lesson-title-by-slug [_ slug]
    (some-> (query-one db-access {:select [:title] :from [:learn_lessons] :where [:= :slug slug]})
            row->lesson
            :title))

  (update-lesson [_ id attrs]
    (in-transaction
     db-access
     (fn [q]
       (let [row (-> (q {:update [:learn_lessons]
                         :set (assoc (update-row attrs) :updated_at (jt/local-date-time))
                         :returning [:*]
                         :where [:= :id id]})
                     first
                     row->lesson)]
         (when (contains? attrs :topics)
           (topic-links/save-topic-links! q :lesson id (:topics attrs)))
         (topic-links/with-topics q :lesson row)))))

  (delete-lesson [_ id]
    (query db-access {:delete-from [:learn_lessons] :where [:= :id id]}))

  (list-lessons [_ {:keys [limit offset published-before] :or {limit 5 offset 0}}]
    (let [lessons (->> (cond-> {:select [:*] :from [:learn_lessons]}
                         published-before
                         (assoc :where [:<= :publish_at published-before]
                                :order-by [[:publish_at :asc] [:created_at :asc] [:id :asc]])
                         (nil? published-before)
                         (assoc :order-by [[:created_at :desc]] :limit limit :offset offset))
                       (query db-access)
                       (mapv row->lesson))
          topics (topic-links/topics-by-item (partial query db-access) :lesson (mapv :id lessons))]
      (mapv #(assoc % :topics (get topics (:id %) [])) lessons)))

  (count-lessons [_]
    (->> {:select [[[:count :*] :count]] :from [:learn_lessons]}
         (query-one db-access)
         :count)))

(defn new-db-lesson-repository
  [db-access]
  (->DbLessonRepository db-access))
