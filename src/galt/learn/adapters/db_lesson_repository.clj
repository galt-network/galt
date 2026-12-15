(ns galt.learn.adapters.db-lesson-repository
  (:require
    [camel-snake-kebab.core :as csk]
    [charred.api :as charred]
    [clojure.string :as str]
    [galt.core.adapters.db-access :refer [query query-one in-transaction]]
    [galt.learn.adapters.topic-links :as topic-links]
    [galt.learn.domain.lesson-repository :refer [LessonRepository]]
    [java-time.api :as jt])
  (:import (java.sql Timestamp)))

(defn- decode-markdown-images
  [value]
  (cond
    (map? value) value
    (and (string? value) (not (str/blank? value)))
    (try
      (let [parsed (charred/read-json value)]
        (when (map? parsed) parsed))
      (catch Exception _ nil))
    :else nil))

(defn- encode-markdown-images
  [images]
  (when (map? images)
    (charred/write-json-str images)))

(defn- row->map
  [row]
  (when row
    (let [m (into {}
                  (map (fn [[k v]]
                         [(keyword (csk/->kebab-case (name k)))
                          (if (instance? Timestamp v) (.toLocalDateTime v) v)]))
                  row)]
      (cond-> m
        (contains? m :markdown-images)
        (update :markdown-images decode-markdown-images)))))

(defn- load-quiz
  [q-fn lesson-id]
  (when-let [quiz-row (row->map (first (q-fn {:select [:*]
                                              :from [:learn_quizzes]
                                              :where [:= :lesson_id lesson-id]})))]
    (let [questions (mapv row->map (q-fn {:select [:*]
                                          :from [:learn_quiz_questions]
                                          :where [:= :quiz_id (:id quiz-row)]
                                          :order-by [[:position :asc] [:created_at :asc]]}))
          answers-by-q (if (seq questions)
                         (->> (q-fn {:select [:*]
                                     :from [:learn_quiz_answers]
                                     :where [:in :question_id (mapv :id questions)]
                                     :order-by [[:position :asc] [:created_at :asc]]})
                              (map row->map)
                              (group-by :question-id))
                         {})]
      {:id (:id quiz-row)
       :disabled (boolean (:disabled quiz-row))
       :questions (mapv (fn [{:keys [id prompt]}]
                          {:id id
                           :prompt prompt
                           :answers (mapv (fn [{:keys [id body is-correct]}]
                                            {:id id :body body :correct? (boolean is-correct)})
                                          (get answers-by-q id []))})
                        questions)})))

(defn- with-quiz
  [q-fn lesson]
  (if-let [quiz (and lesson (load-quiz q-fn (:id lesson)))]
    (assoc lesson :quiz quiz)
    lesson))

(defn- with-lesson-details
  [q-fn lesson]
  (->> (topic-links/with-topics q-fn :lesson lesson)
       (with-quiz q-fn)))

(defn- row-id
  [row]
  (:id (row->map row)))

(defn- delete-removed-children!
  [q-fn table parent-col parent-id existing-ids kept-ids]
  (when (seq existing-ids)
    (q-fn {:delete-from [table]
           :where (if (seq kept-ids)
                    [:and [:= parent-col parent-id] [:not-in :id (vec kept-ids)]]
                    [:= parent-col parent-id])})))

(defn- save-quiz-answers!
  [q-fn question-id answers]
  (let [existing-ids (set (map row-id (q-fn {:select [:id]
                                             :from [:learn_quiz_answers]
                                             :where [:= :question_id question-id]})))
        kept-ids (set (keep #(when (contains? existing-ids (:id %)) (:id %)) answers))]
    (delete-removed-children! q-fn :learn_quiz_answers :question_id question-id existing-ids kept-ids)
    (when (seq kept-ids)
      (q-fn {:update [:learn_quiz_answers]
             :set {:is_correct false}
             :where [:= :question_id question-id]}))
    (doseq [[idx {:keys [id body correct?]}] (map-indexed vector answers)]
      (if (contains? kept-ids id)
        (q-fn {:update [:learn_quiz_answers]
               :set {:body body :is_correct (boolean correct?) :position idx :updated_at (jt/local-date-time)}
               :where [:and [:= :id id] [:= :question_id question-id]]})
        (q-fn {:insert-into [:learn_quiz_answers]
               :values [{:question_id question-id :body body :is_correct (boolean correct?) :position idx}]
               :returning [:id]})))))

(defn- save-quiz-questions!
  [q-fn quiz-id questions]
  (let [existing-ids (set (map row-id (q-fn {:select [:id]
                                             :from [:learn_quiz_questions]
                                             :where [:= :quiz_id quiz-id]})))
        kept-ids (set (keep #(when (contains? existing-ids (:id %)) (:id %)) questions))]
    (delete-removed-children! q-fn :learn_quiz_questions :quiz_id quiz-id existing-ids kept-ids)
    (doseq [[idx {:keys [id prompt answers]}] (map-indexed vector questions)]
      (let [question-id (if (contains? kept-ids id)
                          (do
                            (q-fn {:update [:learn_quiz_questions]
                                   :set {:prompt prompt :position idx :updated_at (jt/local-date-time)}
                                   :where [:and [:= :id id] [:= :quiz_id quiz-id]]})
                            id)
                          (row-id (first (q-fn {:insert-into [:learn_quiz_questions]
                                                :values [{:quiz_id quiz-id :prompt prompt :position idx}]
                                                :returning [:id]}))))]
        (save-quiz-answers! q-fn question-id answers)))))

(defn- save-quiz!
  [q-fn lesson-id {:keys [disabled questions] :as quiz}]
  (when quiz
    (let [existing-id (row-id (first (q-fn {:select [:id]
                                            :from [:learn_quizzes]
                                            :where [:= :lesson_id lesson-id]})))]
      (if disabled
        (when existing-id
          (q-fn {:update [:learn_quizzes]
                 :set {:disabled true :updated_at (jt/local-date-time)}
                 :where [:= :id existing-id]}))
        (let [quiz-id (if existing-id
                        (do
                          (q-fn {:update [:learn_quizzes]
                                 :set {:disabled false :updated_at (jt/local-date-time)}
                                 :where [:= :id existing-id]})
                          existing-id)
                        (row-id (first (q-fn {:insert-into [:learn_quizzes]
                                              :values [{:lesson_id lesson-id :disabled false}]
                                              :returning [:id]}))))]
          (save-quiz-questions! q-fn quiz-id questions))))))

(def ^:private update-columns
  [:title :slug :summary :content :thumbnail-key
   :video-url :video-key :markdown-images :publish-at :reward-obj :is-free])

(defn- update-row
  [attrs]
  (cond-> (select-keys attrs update-columns)
    (contains? attrs :markdown-images)
    (update :markdown-images encode-markdown-images)))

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
                     row->map)]
         (topic-links/save-topic-links! q :lesson (:id row) (:topics lesson))
         (save-quiz! q (:id row) (:quiz lesson))
         (with-lesson-details q row)))))

  (find-lesson-by-id [_ id]
    (when-let [lesson (-> (query-one db-access {:select [:*] :from [:learn_lessons] :where [:= :id id]})
                          row->map)]
      (with-lesson-details (partial query db-access) lesson)))

  (find-lesson-by-slug [_ slug]
    (when-let [lesson (-> (query-one db-access {:select [:*] :from [:learn_lessons] :where [:= :slug slug]})
                          row->map)]
      (with-lesson-details (partial query db-access) lesson)))

  (find-lesson-title-by-slug [_ slug]
    (some-> (query-one db-access {:select [:title] :from [:learn_lessons] :where [:= :slug slug]})
            row->map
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
                     row->map)]
         (when (contains? attrs :topics)
           (topic-links/save-topic-links! q :lesson id (:topics attrs)))
         (save-quiz! q id (:quiz attrs))
         (with-lesson-details q row)))))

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
                       (mapv row->map))
          topics (topic-links/topics-by-item (partial query db-access) :lesson (mapv :id lessons))]
      (mapv #(assoc % :topics (get topics (:id %) [])) lessons)))

  (count-lessons [_]
    (->> {:select [[[:count :*] :count]] :from [:learn_lessons]}
         (query-one db-access)
         :count)))

(defn new-db-lesson-repository
  [db-access]
  (->DbLessonRepository db-access))
