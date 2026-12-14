(ns galt.learn.adapters.db-learning-progress-repository
  (:require [camel-snake-kebab.core :as csk]
            [galt.core.adapters.db-access :refer [in-transaction query query-one]]
            [galt.learn.domain.learning-progress-repository :refer [LearningProgressRepository]]
            [java-time.api :as jt])
  (:import (java.sql Timestamp)))

(defn- row->map
  [row]
  (when row
    (into {}
          (map (fn [[k v]]
                 [(keyword (csk/->kebab-case (name k)))
                  (if (instance? Timestamp v) (.toLocalDateTime ^Timestamp v) v)]))
          row)))

(defn- progress-row->map
  [row]
  (when-let [m (row->map row)]
    {:id (:id m)
     :user-id (:user-id m)
     :lesson-id (:lesson-id m)
     :reading-seconds (or (:reading-seconds m) 0)
     :completed-at (:completed-at m)}))

(defn- answer-row->map
  [row]
  (let [m (row->map row)]
    {:id (:id m)
     :take-id (:take-id m)
     :question-id (:question-id m)
     :answer-id (:answer-id m)
     :is-correct? (boolean (:is-correct m))
     :answered-at (:answered-at m)}))

(defn- take-row->map
  [row answers]
  (when-let [m (row->map row)]
    {:id (:id m)
     :user-id (:user-id m)
     :lesson-id (:lesson-id m)
     :quiz-id (:quiz-id m)
     :started-at (:started-at m)
     :completed-at (:completed-at m)
     :answers (mapv answer-row->map answers)}))

(defn- answers-for-take
  [q take-id]
  (q {:select [:*]
      :from [:learn_quiz_take_answers]
      :where [:= :take_id take-id]
      :order-by [[:answered_at :asc] [:id :asc]]}))

(defn- ensure-progress-row!
  [q user-id lesson-id]
  (q {:insert-into [:learn_lesson_progress]
      :values [{:user_id user-id
                :lesson_id lesson-id
                :reading_seconds 0}]
      :on-conflict [:user_id :lesson_id]
      :do-nothing true})
  (row->map
   (first (q {:select [:*]
              :from [:learn_lesson_progress]
              :where [:and [:= :user_id user-id] [:= :lesson_id lesson-id]]}))))

(defrecord DbLearningProgressRepository [db-access]
  LearningProgressRepository
  (find-lesson-progress [_ user-id lesson-id]
    (progress-row->map
     (query-one db-access {:select [:*]
                           :from [:learn_lesson_progress]
                           :where [:and [:= :user_id user-id] [:= :lesson_id lesson-id]]})))

  (list-user-lesson-progress [_ user-id lesson-ids]
    (if (empty? lesson-ids)
      {}
      (->> (query db-access {:select [:*]
                             :from [:learn_lesson_progress]
                             :where [:and [:= :user_id user-id] [:in :lesson_id (vec lesson-ids)]]})
           (map progress-row->map)
           (into {} (map (juxt :lesson-id identity))))))

  (add-reading-seconds! [_ user-id lesson-id delta-seconds max-seconds]
    (in-transaction
     db-access
     (fn [q]
       (let [row (ensure-progress-row! q user-id lesson-id)
             current (or (:reading-seconds row) 0)
             updated (min (max 0 max-seconds) (+ current (max 0 delta-seconds)))
             now (jt/local-date-time)]
         (-> (q {:update [:learn_lesson_progress]
                 :set {:reading_seconds updated :updated_at now}
                 :where [:= :id (:id row)]
                 :returning [:*]})
             first
             progress-row->map)))))

  (complete-lesson! [_ user-id lesson-id reward-obj]
    (in-transaction
     db-access
     (fn [q]
       (ensure-progress-row! q user-id lesson-id)
       (let [now (jt/local-date-time)
             updated (row->map
                      (first (q {:update [:learn_lesson_progress]
                                 :set {:completed_at now :updated_at now}
                                 :where [:and
                                         [:= :user_id user-id]
                                         [:= :lesson_id lesson-id]
                                         [:= :completed_at nil]]
                                 :returning [:*]})))]
         (if updated
           (do
             (q {:insert-into [:learn_lesson_obj_rewards]
                 :values [{:user_id user-id
                           :lesson_id lesson-id
                           :amount_obj (max 0 (or reward-obj 0))
                           :awarded_at now}]
                 :on-conflict [:user_id :lesson_id]
                 :do-nothing true})
             {:newly-completed? true
              :completed-at (:completed-at updated)
              :reward-obj (max 0 (or reward-obj 0))})
           {:newly-completed? false
            :completed-at (:completed-at
                           (row->map
                            (first (q {:select [:completed_at]
                                       :from [:learn_lesson_progress]
                                       :where [:and [:= :user_id user-id] [:= :lesson_id lesson-id]]}))))
            :reward-obj 0})))))

  (find-latest-quiz-take [_ user-id lesson-id]
    (when-let [take-row (row->map
                         (first (query db-access
                                       {:select [:*]
                                        :from [:learn_quiz_takes]
                                        :where [:and [:= :user_id user-id] [:= :lesson_id lesson-id]]
                                        :order-by [[:started_at :desc] [:id :desc]]
                                        :limit 1})))]
      (take-row->map take-row (answers-for-take (partial query db-access) (:id take-row)))))

  (start-quiz-take! [_ user-id lesson-id quiz-id]
    (let [now (jt/local-date-time)
          row (first (query db-access
                            {:insert-into [:learn_quiz_takes]
                             :values [{:user_id user-id
                                       :lesson_id lesson-id
                                       :quiz_id quiz-id
                                       :started_at now}]
                             :returning [:*]}))]
      (take-row->map row [])))

  (record-quiz-answer! [_ {:keys [take-id question-id answer-id is-correct? complete-take?]}]
    (in-transaction
     db-access
     (fn [q]
       (let [now (jt/local-date-time)]
         (q {:insert-into [:learn_quiz_take_answers]
             :values [{:take_id take-id
                       :question_id question-id
                       :answer_id answer-id
                       :is_correct (boolean is-correct?)
                       :answered_at now}]
             :on-conflict [:take_id :question_id]
             :do-nothing true})
         (when complete-take?
           (q {:update [:learn_quiz_takes]
               :set {:completed_at now}
               :where [:and [:= :id take-id] [:= :completed_at nil]]}))
         (let [take-row (first (q {:select [:*]
                                   :from [:learn_quiz_takes]
                                   :where [:= :id take-id]}))]
           (take-row->map take-row (answers-for-take q take-id)))))))

  (best-quiz-scores-by-lesson [_ user-id lesson-ids]
    (if (empty? lesson-ids)
      {}
      (let [takes (mapv row->map
                        (query db-access {:select [:id :lesson_id]
                                          :from [:learn_quiz_takes]
                                          :where [:and [:= :user_id user-id] [:in :lesson_id (vec lesson-ids)]]}))]
        (if (empty? takes)
          {}
          (let [take->lesson (into {} (map (juxt :id :lesson-id)) takes)
                answers (mapv row->map
                              (query db-access {:select [:take_id :is_correct]
                                                :from [:learn_quiz_take_answers]
                                                :where [:and
                                                        [:in :take_id (mapv :id takes)]
                                                        [:= :is_correct true]]}))
                correct-by-take (frequencies (map :take-id answers))]
            (reduce (fn [acc [take-id correct-count]]
                      (let [lesson-id (get take->lesson take-id)]
                        (update acc lesson-id (fnil max 0) correct-count)))
                    (into {} (map (fn [{:keys [lesson-id]}] [lesson-id 0])) takes)
                    correct-by-take))))))

  (enabled-quiz-question-counts [_ lesson-ids]
    (if (empty? lesson-ids)
      {}
      (let [quizzes (mapv row->map
                          (query db-access {:select [:id :lesson_id]
                                            :from [:learn_quizzes]
                                            :where [:and
                                                    [:in :lesson_id (vec lesson-ids)]
                                                    [:= :disabled false]]}))]
        (if (empty? quizzes)
          {}
          (let [quiz->lesson (into {} (map (juxt :id :lesson-id)) quizzes)
                questions (mapv row->map
                                (query db-access {:select [:quiz_id]
                                                  :from [:learn_quiz_questions]
                                                  :where [:in :quiz_id (mapv :id quizzes)]}))]
            (reduce (fn [acc {:keys [quiz-id]}]
                      (update acc (get quiz->lesson quiz-id) (fnil inc 0)))
                    {}
                    questions)))))))

(defn new-db-learning-progress-repository
  [db-access]
  (->DbLearningProgressRepository db-access))
