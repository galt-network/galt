(ns galt.learn.adapters.db-learn-content-repository
  (:require [camel-snake-kebab.core :as csk]
            [clojure.set :as set]
            [galt.core.adapters.db-access :refer [query query-one in-transaction]]
            [galt.learn.domain.curriculum-repository :as cr]
            [galt.learn.domain.module-repository :as mr])
  (:import (java.sql Array Timestamp)
           (java.time LocalDateTime)))

(def ^:private content-keys #{:title :summary :topics :content :thumbnail-key :publish-at})

(defn- row->content
  [row]
  (when row
    (reduce-kv (fn [acc k v]
                 (let [k (keyword (csk/->kebab-case (name k)))
                       v (if (instance? Timestamp v) (.toLocalDateTime ^Timestamp v) v)
                       v (if (= k :topics)
                           (vec (cond-> v (instance? Array v) (.getArray)))
                           v)]
                   (assoc acc k v)))
               {}
               row)))

(defn- content-columns
  [content]
  (let [columns (select-keys content content-keys)]
    (cond-> (set/rename-keys columns {:thumbnail-key :thumbnail_key :publish-at :publish_at})
      (contains? columns :topics) (update :topics #(into-array String (or % []))))))

(defn- link-ids
  [db-access table parent-column parent-id child-column]
  (->> {:select [child-column]
        :from [table]
        :where [:= parent-column parent-id]
        :order-by [[:position :asc]]}
       (query db-access)
       (mapv (comp first vals))))

(defn- save-links!
  [db-access table parent-column parent-id child-column child-ids]
  (in-transaction
   db-access
   (fn [tx-query]
     (tx-query {:delete-from [table] :where [:= parent-column parent-id]})
     (doseq [[position child-id] (map-indexed vector (distinct child-ids))]
       (tx-query {:insert-into [table]
                  :values [{parent-column parent-id child-column child-id :position (inc position)}]})))))

(defn- touched
  [attrs]
  (assoc (content-columns attrs) :updated_at (LocalDateTime/now)))

(defrecord DbModuleRepository [db-access]
  mr/ModuleRepository
  (add-module [_ module lesson-ids]
    (let [row (-> (query db-access {:insert-into [:learn_modules]
                                    :values [(content-columns module)]
                                    :returning [:*]})
                  first
                  row->content)]
      (save-links! db-access :learn_module_lessons :module_id (:id row) :lesson_id lesson-ids)
      (assoc row :lesson-ids (vec (distinct lesson-ids)))))

  (find-module-by-id [_ id]
    (when-let [module (-> (query-one db-access {:select [:*] :from [:learn_modules] :where [:= :id id]})
                          row->content)]
      (assoc module :lesson-ids (link-ids db-access :learn_module_lessons :module_id id :lesson_id))))

  (update-module [_ id attrs lesson-ids]
    (query db-access {:update [:learn_modules] :set (touched attrs) :where [:= :id id]})
    (save-links! db-access :learn_module_lessons :module_id id :lesson_id lesson-ids)
    id)

  (delete-module [_ id]
    (query db-access {:delete-from [:learn_modules] :where [:= :id id]}))

  (list-modules [_ {:keys [limit offset] :or {limit 100 offset 0}}]
    (->> {:select [:*]
          :from [:learn_modules]
          :order-by [[:created_at :desc]]
          :limit limit
          :offset offset}
         (query db-access)
         (mapv (fn [row]
                 (let [module (row->content row)]
                   (assoc module
                          :lesson-ids (link-ids db-access :learn_module_lessons :module_id (:id module) :lesson_id)
                          :lessons (->> {:select [:l.id :l.title :l.publish_at]
                                         :from [[:learn_module_lessons :ml]]
                                         :join [[:learn_lessons :l] [:= :l.id :ml.lesson_id]]
                                         :where [:= :ml.module_id (:id module)]
                                         :order-by [[:ml.position :asc]]}
                                        (query db-access)
                                        (mapv row->content))))))))

  (count-modules [_]
    (-> (query-one db-access {:select [[[:count :*] :count]] :from [:learn_modules]}) :count))

  (module-titles-by-lesson [_ lesson-ids]
    (if (empty? lesson-ids)
      {}
      (->> {:select [:ml.lesson_id :m.title]
            :from [[:learn_module_lessons :ml]]
            :join [[:learn_modules :m] [:= :m.id :ml.module_id]]
            :where [:in :ml.lesson_id (vec lesson-ids)]}
           (query db-access)
           (map row->content)
           (reduce (fn [acc {:keys [lesson-id title]}] (update acc lesson-id (fnil conj []) title)) {})))))

(defn new-db-module-repository
  [db-access]
  (->DbModuleRepository db-access))

(defrecord DbCurriculumRepository [db-access]
  cr/CurriculumRepository
  (add-curriculum [_ curriculum module-ids]
    (let [row (-> (query db-access {:insert-into [:learn_curricula]
                                    :values [(content-columns curriculum)]
                                    :returning [:*]})
                  first
                  row->content)]
      (save-links! db-access :learn_curriculum_modules :curriculum_id (:id row) :module_id module-ids)
      (assoc row :module-ids (vec (distinct module-ids)))))

  (find-curriculum-by-id [_ id]
    (when-let [curriculum (-> (query-one db-access {:select [:*] :from [:learn_curricula] :where [:= :id id]})
                              row->content)]
      (assoc curriculum :module-ids (link-ids db-access :learn_curriculum_modules :curriculum_id id :module_id))))

  (update-curriculum [_ id attrs module-ids]
    (query db-access {:update [:learn_curricula] :set (touched attrs) :where [:= :id id]})
    (save-links! db-access :learn_curriculum_modules :curriculum_id id :module_id module-ids)
    id)

  (delete-curriculum [_ id]
    (query db-access {:delete-from [:learn_curricula] :where [:= :id id]}))

  (list-curricula [_ {:keys [limit offset] :or {limit 5 offset 0}}]
    (->> {:select [:*]
          :from [:learn_curricula]
          :order-by [[:created_at :desc]]
          :limit limit
          :offset offset}
         (query db-access)
         (mapv (fn [row]
                 (let [curriculum (row->content row)]
                   (assoc curriculum
                          :module-ids (link-ids db-access :learn_curriculum_modules :curriculum_id (:id curriculum) :module_id)
                          :modules (->> {:select [:m.id :m.title :m.publish_at]
                                         :from [[:learn_curriculum_modules :cm]]
                                         :join [[:learn_modules :m] [:= :m.id :cm.module_id]]
                                         :where [:= :cm.curriculum_id (:id curriculum)]
                                         :order-by [[:cm.position :asc]]}
                                        (query db-access)
                                        (mapv row->content))))))))

  (count-curricula [_]
    (-> (query-one db-access {:select [[[:count :*] :count]] :from [:learn_curricula]}) :count)))

(defn new-db-curriculum-repository
  [db-access]
  (->DbCurriculumRepository db-access))
