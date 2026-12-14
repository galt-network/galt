(ns galt.learn.adapters.db-learning-progress-repository-test
  (:require [clojure.test :refer [deftest is]]
            [galt.learn.adapters.db-learning-progress-repository :as progress-repo]
            [galt.learn.adapters.db-lesson-repository :as lesson-repo]
            [galt.learn.adapters.fake-db :as fake]
            [galt.learn.domain.learning-progress-repository :as lpr]
            [galt.learn.domain.lesson-repository :as lr]))

(defn- add-lesson-with-quiz!
  [db & {:keys [disabled?] :or {disabled? false}}]
  (let [repo (lesson-repo/new-db-lesson-repository db)
        id (random-uuid)]
    (lr/add-lesson
     repo
     {:id id
      :title "Sound Money"
      :slug (str "sound-money-" id)
      :summary "Summary"
      :topics []
      :content "Body"
      :reward-obj 25
      :quiz {:disabled disabled?
             :questions [{:prompt "Q1?"
                          :answers [{:body "Right 1" :correct? true}
                                    {:body "Wrong 1" :correct? false}]}
                         {:prompt "Q2?"
                          :answers [{:body "Wrong 2" :correct? false}
                                    {:body "Right 2" :correct? true}]}]}})))

(deftest add-reading-seconds-accumulates-and-caps-at-max
  (let [{:keys [db]} (fake/new-db)
        repo (progress-repo/new-db-learning-progress-repository db)
        user-id (random-uuid)
        lesson-id (random-uuid)]
    (is (= 15 (:reading-seconds (lpr/add-reading-seconds! repo user-id lesson-id 15 40))))
    (is (= 30 (:reading-seconds (lpr/add-reading-seconds! repo user-id lesson-id 15 40))))
    (is (= 40 (:reading-seconds (lpr/add-reading-seconds! repo user-id lesson-id 15 40))))
    (is (= 40 (:reading-seconds (lpr/find-lesson-progress repo user-id lesson-id))))))

(deftest complete-lesson-latches-completed-at-and-awards-obj-once
  (let [{:keys [db state]} (fake/new-db)
        repo (progress-repo/new-db-learning-progress-repository db)
        user-id (random-uuid)
        lesson-id (random-uuid)
        first-result (lpr/complete-lesson! repo user-id lesson-id 25)
        second-result (lpr/complete-lesson! repo user-id lesson-id 50)]
    (is (true? (:newly-completed? first-result)))
    (is (some? (:completed-at first-result)))
    (is (false? (:newly-completed? second-result)))
    (is (= 1 (count (:learn_lesson_obj_rewards @state))))
    (is (= 25 (:amount_obj (first (vals (:learn_lesson_obj_rewards @state))))))
    (is (some? (:completed-at (lpr/find-lesson-progress repo user-id lesson-id))))))

(deftest quiz-takes-record-answers-resume-and-compute-best-score
  (let [{:keys [db]} (fake/new-db)
        repo (progress-repo/new-db-learning-progress-repository db)
        lesson (add-lesson-with-quiz! db)
        user-id (random-uuid)
        quiz-id (get-in lesson [:quiz :id])
        [q1 q2] (get-in lesson [:quiz :questions])
        [a1-right a1-wrong] (:answers q1)
        [a2-wrong a2-right] (:answers q2)
        take-1 (lpr/start-quiz-take! repo user-id (:id lesson) quiz-id)]
    (is (nil? (:completed-at take-1)))
    (lpr/record-quiz-answer! repo {:take-id (:id take-1)
                                   :question-id (:id q1)
                                   :answer-id (:id a1-right)
                                   :is-correct? true
                                   :complete-take? false})
    (let [resumed (lpr/find-latest-quiz-take repo user-id (:id lesson))]
      (is (= (:id take-1) (:id resumed)))
      (is (= 1 (count (:answers resumed))))
      (is (nil? (:completed-at resumed))))
    (lpr/record-quiz-answer! repo {:take-id (:id take-1)
                                   :question-id (:id q2)
                                   :answer-id (:id a2-right)
                                   :is-correct? true
                                   :complete-take? true})
    (is (= {(:id lesson) 2}
           (lpr/best-quiz-scores-by-lesson repo user-id [(:id lesson)])))
    (let [take-2 (lpr/start-quiz-take! repo user-id (:id lesson) quiz-id)]
      (lpr/record-quiz-answer! repo {:take-id (:id take-2)
                                     :question-id (:id q1)
                                     :answer-id (:id a1-wrong)
                                     :is-correct? false
                                     :complete-take? false})
      (lpr/record-quiz-answer! repo {:take-id (:id take-2)
                                     :question-id (:id q2)
                                     :answer-id (:id a2-wrong)
                                     :is-correct? false
                                     :complete-take? true})
      (is (= {(:id lesson) 2}
             (lpr/best-quiz-scores-by-lesson repo user-id [(:id lesson)]))))))

(deftest enabled-quiz-question-counts-excludes-disabled-quizzes
  (let [{:keys [db]} (fake/new-db)
        repo (progress-repo/new-db-learning-progress-repository db)
        enabled (add-lesson-with-quiz! db :disabled? false)
        disabled (add-lesson-with-quiz! db :disabled? true)]
    (is (= {(:id enabled) 2}
           (lpr/enabled-quiz-question-counts repo [(:id enabled) (:id disabled)])))))
