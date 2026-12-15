(ns galt.learn.adapters.db-learn-content-repository
  (:require [camel-snake-kebab.core :as csk]
            [clojure.set :as set]
            [galt.core.adapters.db-access :refer [query query-one in-transaction]]
            [galt.learn.adapters.topic-links :as topic-links]
            [galt.learn.domain.curriculum-repository :as cr]
            [galt.learn.domain.module-repository :as mr])
  (:import (java.sql Timestamp)
           (java.time LocalDateTime)))

(def ^:private content-keys #{:title :slug :summary :content :thumbnail-key :publish-at})

(defn- row->content
  [row]
  (when row
    (reduce-kv (fn [acc k v]
                 (let [k (keyword (csk/->kebab-case (name k)))
                       v (if (instance? Timestamp v) (.toLocalDateTime ^Timestamp v) v)]
                   (assoc acc k v)))
               {}
               row)))

(defn- content-columns
  [content]
  (-> (select-keys content content-keys)
      (set/rename-keys {:thumbnail-key :thumbnail_key :publish-at :publish_at})))

(defn- link-ids
  [db-access table parent-column parent-id child-column]
  (->> {:select [child-column]
        :from [table]
        :where [:= parent-column parent-id]
        :order-by [[:position :asc]]}
       (query db-access)
       (mapv (comp first vals))))

(defn- touched
  [attrs]
  (assoc (content-columns attrs) :updated_at (LocalDateTime/now)))

(defrecord DbModuleRepository [db-access]
  mr/ModuleRepository
  (add-module [_ module lesson-ids]
    (in-transaction
     db-access
     (fn [q]
       (let [row (-> (q {:insert-into [:learn_modules]
                         :values [(content-columns module)]
                         :returning [:*]})
                     first
                     row->content)]
         (topic-links/save-topic-links! q :module (:id row) (:topics module))
         (topic-links/save-child-links! q :learn_module_lessons :module_id (:id row) :lesson_id lesson-ids)
         (assoc (topic-links/with-topics q :module row) :lesson-ids (vec (distinct lesson-ids)))))))

  (find-module-by-id [_ id]
    (when-let [module (-> (query-one db-access {:select [:*] :from [:learn_modules] :where [:= :id id]})
                          row->content)]
      (assoc (topic-links/with-topics (partial query db-access) :module module)
             :lesson-ids (link-ids db-access :learn_module_lessons :module_id id :lesson_id))))

  (find-module-by-slug [_ slug]
    (when-let [module (-> (query-one db-access {:select [:*] :from [:learn_modules] :where [:= :slug slug]})
                          row->content)]
      (assoc (topic-links/with-topics (partial query db-access) :module module)
             :lesson-ids (link-ids db-access :learn_module_lessons :module_id (:id module) :lesson_id))))

  (find-module-title-by-slug [_ slug]
    (some-> (query-one db-access {:select [:title] :from [:learn_modules] :where [:= :slug slug]})
            row->content
            :title))

  (update-module [_ id attrs lesson-ids]
    (in-transaction
     db-access
     (fn [q]
       (q {:update [:learn_modules] :set (touched attrs) :where [:= :id id]})
       (when (contains? attrs :topics)
         (topic-links/save-topic-links! q :module id (:topics attrs)))
       (topic-links/save-child-links! q :learn_module_lessons :module_id id :lesson_id lesson-ids)))
    id)

  (delete-module [_ id]
    (query db-access {:delete-from [:learn_modules] :where [:= :id id]}))

  (list-modules [_ {:keys [limit offset published-before] :or {limit 100 offset 0}}]
    (let [modules (->> (cond-> {:select [:*] :from [:learn_modules]}
                         published-before
                         (assoc :where [:<= :publish_at published-before]
                                :order-by [[:publish_at :asc] [:created_at :asc] [:id :asc]])
                         (nil? published-before)
                         (assoc :order-by [[:created_at :desc]] :limit limit :offset offset))
                       (query db-access)
                       (mapv row->content))
          topics (topic-links/topics-by-item (partial query db-access) :module (mapv :id modules))]
      (mapv (fn [module]
              (assoc module
                     :topics (get topics (:id module) [])
                     :lesson-ids (link-ids db-access :learn_module_lessons :module_id (:id module) :lesson_id)
                     :lessons (->> {:select [:l.id :l.title :l.publish_at]
                                    :from [[:learn_module_lessons :ml]]
                                    :join [[:learn_lessons :l] [:= :l.id :ml.lesson_id]]
                                    :where [:= :ml.module_id (:id module)]
                                    :order-by [[:ml.position :asc]]}
                                   (query db-access)
                                   (mapv row->content))))
            modules)))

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
    (in-transaction
     db-access
     (fn [q]
       (let [row (-> (q {:insert-into [:learn_curricula]
                         :values [(content-columns curriculum)]
                         :returning [:*]})
                     first
                     row->content)]
         (topic-links/save-topic-links! q :curriculum (:id row) (:topics curriculum))
         (topic-links/save-child-links! q :learn_curriculum_modules :curriculum_id (:id row) :module_id module-ids)
         (assoc (topic-links/with-topics q :curriculum row) :module-ids (vec (distinct module-ids)))))))

  (find-curriculum-by-id [_ id]
    (when-let [curriculum (-> (query-one db-access {:select [:*] :from [:learn_curricula] :where [:= :id id]})
                              row->content)]
      (assoc (topic-links/with-topics (partial query db-access) :curriculum curriculum)
             :module-ids (link-ids db-access :learn_curriculum_modules :curriculum_id id :module_id))))

  (find-curriculum-by-slug [_ slug]
    (when-let [curriculum (-> (query-one db-access {:select [:*] :from [:learn_curricula] :where [:= :slug slug]})
                              row->content)]
      (assoc (topic-links/with-topics (partial query db-access) :curriculum curriculum)
             :module-ids (link-ids db-access :learn_curriculum_modules :curriculum_id (:id curriculum) :module_id))))

  (find-curriculum-title-by-slug [_ slug]
    (some-> (query-one db-access {:select [:title] :from [:learn_curricula] :where [:= :slug slug]})
            row->content
            :title))

  (update-curriculum [_ id attrs module-ids]
    (in-transaction
     db-access
     (fn [q]
       (q {:update [:learn_curricula] :set (touched attrs) :where [:= :id id]})
       (when (contains? attrs :topics)
         (topic-links/save-topic-links! q :curriculum id (:topics attrs)))
       (topic-links/save-child-links! q :learn_curriculum_modules :curriculum_id id :module_id module-ids)))
    id)

  (delete-curriculum [_ id]
    (query db-access {:delete-from [:learn_curricula] :where [:= :id id]}))

  (list-curricula [_ {:keys [limit offset published-before] :or {limit 5 offset 0}}]
    (let [curricula (->> (cond-> {:select [:*] :from [:learn_curricula]}
                           published-before
                           (assoc :where [:<= :publish_at published-before]
                                  :order-by [[:publish_at :asc] [:created_at :asc] [:id :asc]])
                           (nil? published-before)
                           (assoc :order-by [[:created_at :desc]] :limit limit :offset offset))
                         (query db-access)
                         (mapv row->content))
          topics (topic-links/topics-by-item (partial query db-access) :curriculum (mapv :id curricula))]
      (mapv (fn [curriculum]
              (assoc curriculum
                     :topics (get topics (:id curriculum) [])
                     :module-ids (link-ids db-access :learn_curriculum_modules :curriculum_id (:id curriculum) :module_id)
                     :modules (->> {:select [:m.id :m.title :m.publish_at]
                                    :from [[:learn_curriculum_modules :cm]]
                                    :join [[:learn_modules :m] [:= :m.id :cm.module_id]]
                                    :where [:= :cm.curriculum_id (:id curriculum)]
                                    :order-by [[:cm.position :asc]]}
                                   (query db-access)
                                   (mapv row->content))))
            curricula)))

  (count-curricula [_]
    (-> (query-one db-access {:select [[[:count :*] :count]] :from [:learn_curricula]}) :count)))

(defn new-db-curriculum-repository
  [db-access]
  (->DbCurriculumRepository db-access))
