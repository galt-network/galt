(ns galt.learn.adapters.db-lesson-repository-test
  (:require [clojure.test :refer [deftest is testing]]
            [galt.learn.adapters.db-lesson-repository :as repo]
            [galt.learn.adapters.fake-db :as fake]
            [galt.learn.domain.lesson-repository :as lesson-repo])
  (:import (java.time LocalDateTime)))

(defn- lesson
  [id topics]
  {:id id
   :title "Sound Money"
   :slug "sound-money"
   :summary "Summary"
   :topics topics
   :content "Body"
   :reward-obj 5})

(defn- published-lesson
  [id publish-at topics]
  (assoc (lesson id topics) :publish-at publish-at))

(defn- write-tables
  [state]
  (->> (fake/writes state)
       (map (comp first :insert-into second))
       (remove nil?)
       set))

(deftest add-lesson-saves-topics-and-links-in-one-transaction
  (let [{:keys [db state]} (fake/new-db)
        repository (repo/new-db-lesson-repository db)
        id (random-uuid)]
    (is (= ["money" "praxeology"]
           (:topics (lesson-repo/add-lesson repository (lesson id ["praxeology" "money"])))))
    (is (every? #(= :inside (first %)) (fake/writes state)))
    (is (= #{:learn_lessons :learn_topics :learn_lesson_topics} (write-tables state)))
    (is (= ["money" "praxeology"] (:topics (lesson-repo/find-lesson-by-id repository id))))))

(deftest reads-return-topics-alphabetically
  (let [{:keys [db]} (fake/new-db)
        repository (repo/new-db-lesson-repository db)
        id (random-uuid)]
    (lesson-repo/add-lesson repository (lesson id ["zulu" "alpha" "mike"]))
    (is (= ["alpha" "mike" "zulu"] (:topics (lesson-repo/find-lesson-by-id repository id))))
    (is (= ["alpha" "mike" "zulu"] (:topics (lesson-repo/find-lesson-by-slug repository "sound-money"))))
    (is (= ["alpha" "mike" "zulu"] (:topics (first (lesson-repo/list-lessons repository {})))))))

(deftest update-lesson-replaces-topics-in-one-transaction
  (let [{:keys [db state]} (fake/new-db)
        repository (repo/new-db-lesson-repository db)
        id (random-uuid)]
    (lesson-repo/add-lesson repository (lesson id ["old" "topics"]))
    (swap! state assoc :writes [])
    (lesson-repo/update-lesson repository id {:topics ["beta" "alpha"]})
    (is (= ["alpha" "beta"] (:topics (lesson-repo/find-lesson-by-id repository id))))
    (is (every? #(= :inside (first %)) (fake/writes state)))
    (is (some #(= :learn_lesson_topics (first (:delete-from (second %)))) (fake/writes state)))))

(deftest updating-without-topics-keeps-the-links
  (let [{:keys [db]} (fake/new-db)
        repository (repo/new-db-lesson-repository db)
        id (random-uuid)]
    (lesson-repo/add-lesson repository (lesson id ["kept"]))
    (lesson-repo/update-lesson repository id {:publish-at nil})
    (is (= ["kept"] (:topics (lesson-repo/find-lesson-by-id repository id))))))

(deftest slug-owner-reads-only-the-title
  (let [{:keys [db]} (fake/new-db)
        repository (repo/new-db-lesson-repository db)
        id (random-uuid)]
    (lesson-repo/add-lesson repository (lesson id ["money"]))
    (is (= "Sound Money" (lesson-repo/find-lesson-title-by-slug repository "sound-money")))
    (is (nil? (lesson-repo/find-lesson-title-by-slug repository "missing")))))

(deftest list-lessons-published-before-includes-published-rows-oldest-first
  (let [{:keys [db]} (fake/new-db)
        repository (repo/new-db-lesson-repository db)
        cut-off (LocalDateTime/of 2026 3 1 12 0)
        at-cut-off (random-uuid)
        just-before (random-uuid)
        draft (random-uuid)
        scheduled (random-uuid)]
    (lesson-repo/add-lesson repository (published-lesson at-cut-off cut-off ["sound"]))
    (lesson-repo/add-lesson repository (published-lesson just-before (.minusHours cut-off 1) ["money"]))
    (lesson-repo/add-lesson repository (published-lesson draft nil []))
    (lesson-repo/add-lesson repository (published-lesson scheduled (.plusHours cut-off 1) []))
    (let [published (lesson-repo/list-lessons repository {:published-before cut-off})]
      (is (= [just-before at-cut-off] (mapv :id published)))
      (is (= [["money"] ["sound"]] (mapv :topics published))))
    (let [all (lesson-repo/list-lessons repository {})]
      (is (= 4 (count all)))
      (is (every? #(contains? % :topics) all)))))

(deftest list-lessons-published-before-skips-paging
  (let [{:keys [db]} (fake/new-db)
        repository (repo/new-db-lesson-repository db)
        cut-off (LocalDateTime/of 2026 3 1 12 0)]
    (dotimes [_ 7]
      (lesson-repo/add-lesson repository (published-lesson (random-uuid) (.minusDays cut-off 1) [])))
    (is (= 7 (count (lesson-repo/list-lessons repository {:published-before cut-off}))))
    (is (= 5 (count (lesson-repo/list-lessons repository {}))))))

(defn- sample-quiz
  []
  {:disabled false
   :questions [{:prompt "What gives an economic good its value?"
                :answers [{:body "Labor hours" :correct? false}
                          {:body "Marginal utility" :correct? true}
                          {:body "State decree" :correct? false}]}
               {:prompt "Which institution governs voluntary exchange?"
                :answers [{:body "Price signals" :correct? true}
                          {:body "Central planning" :correct? false}]}]})

(deftest add-lesson-with-disabled-quiz-creates-no-quiz-rows
  (let [{:keys [db state]} (fake/new-db)
        repository (repo/new-db-lesson-repository db)
        id (random-uuid)]
    (lesson-repo/add-lesson repository (assoc (lesson id []) :quiz {:disabled true :questions []}))
    (is (empty? (:learn_quizzes @state)))
    (is (empty? (:learn_quiz_questions @state)))
    (is (empty? (:learn_quiz_answers @state)))
    (is (nil? (:quiz (lesson-repo/find-lesson-by-id repository id))))))

(deftest add-lesson-saves-enabled-quiz-in-one-transaction
  (let [{:keys [db state]} (fake/new-db)
        repository (repo/new-db-lesson-repository db)
        id (random-uuid)
        saved (lesson-repo/add-lesson repository (assoc (lesson id ["money"]) :quiz (sample-quiz)))
        loaded (lesson-repo/find-lesson-by-id repository id)]
    (is (every? #(= :inside (first %)) (fake/writes state)))
    (is (= #{:learn_lessons :learn_topics :learn_lesson_topics
             :learn_quizzes :learn_quiz_questions :learn_quiz_answers}
           (write-tables state)))
    (is (false? (get-in saved [:quiz :disabled])))
    (is (= ["What gives an economic good its value?" "Which institution governs voluntary exchange?"]
           (mapv :prompt (get-in loaded [:quiz :questions]))))
    (is (= [false true false]
           (mapv :correct? (get-in loaded [:quiz :questions 0 :answers]))))
    (is (every? uuid? (map :id (get-in loaded [:quiz :questions]))))
    (is (every? uuid? (map :id (get-in loaded [:quiz :questions 0 :answers]))))))

(deftest disabling-a-saved-quiz-sets-disabled-true-and-keeps-saved-questions
  (let [{:keys [db state]} (fake/new-db)
        repository (repo/new-db-lesson-repository db)
        id (random-uuid)]
    (lesson-repo/add-lesson repository (assoc (lesson id []) :quiz (sample-quiz)))
    (swap! state assoc :writes [])
    (lesson-repo/update-lesson repository id
                               {:quiz {:disabled true
                                       :questions [{:prompt "Unsaved draft"
                                                    :answers [{:body "X" :correct? true}
                                                              {:body "Y" :correct? false}]}]}})
    (let [disabled-lesson (lesson-repo/find-lesson-by-id repository id)]
      (is (every? #(= :inside (first %)) (fake/writes state)))
      (is (true? (get-in disabled-lesson [:quiz :disabled])))
      (is (= ["What gives an economic good its value?" "Which institution governs voluntary exchange?"]
             (mapv :prompt (get-in disabled-lesson [:quiz :questions]))))
      (is (= 5 (count (:learn_quiz_answers @state)))))))

(deftest updating-enabled-quiz-hard-deletes-removed-questions-and-answers
  (let [{:keys [db state]} (fake/new-db)
        repository (repo/new-db-lesson-repository db)
        id (random-uuid)
        _ (lesson-repo/add-lesson repository (assoc (lesson id []) :quiz (sample-quiz)))
        initial (lesson-repo/find-lesson-by-id repository id)
        [q1 q2] (get-in initial [:quiz :questions])
        [a1 a2 a3] (:answers q1)
        _ (swap! state assoc :writes [])
        _ (lesson-repo/update-lesson
            repository id
            {:quiz {:disabled false
                    :questions [{:id (:id q1)
                                 :prompt "Updated Q1"
                                 :answers [{:id (:id a1) :body "Labor hours" :correct? false}
                                           {:id (:id a3) :body "Updated A3" :correct? true}
                                           {:id nil :body "New A4" :correct? false}]}
                                {:id nil
                                 :prompt "Brand new Q3"
                                 :answers [{:id nil :body "One" :correct? true}
                                           {:id nil :body "Two" :correct? false}]}]}})
        updated (lesson-repo/find-lesson-by-id repository id)]
    (is (every? #(= :inside (first %)) (fake/writes state)))
    (is (= ["Updated Q1" "Brand new Q3"] (mapv :prompt (get-in updated [:quiz :questions]))))
    (is (= (:id q1) (get-in updated [:quiz :questions 0 :id])))
    (is (= [(:id a1) (:id a3)] (mapv :id (take 2 (get-in updated [:quiz :questions 0 :answers])))))
    (is (= ["Labor hours" "Updated A3" "New A4"]
           (mapv :body (get-in updated [:quiz :questions 0 :answers]))))
    (is (= [false true false]
           (mapv :correct? (get-in updated [:quiz :questions 0 :answers]))))
    (is (not (contains? (:learn_quiz_questions @state) (:id q2))))
    (is (not (contains? (:learn_quiz_answers @state) (:id a2))))
    (is (= 2 (count (:learn_quiz_questions @state))))
    (is (= 5 (count (:learn_quiz_answers @state))))))

(deftest updating-without-quiz-keeps-existing-quiz
  (let [{:keys [db]} (fake/new-db)
        repository (repo/new-db-lesson-repository db)
        id (random-uuid)]
    (lesson-repo/add-lesson repository (assoc (lesson id []) :quiz (sample-quiz)))
    (lesson-repo/update-lesson repository id {:publish-at nil})
    (is (= 2 (count (get-in (lesson-repo/find-lesson-by-id repository id) [:quiz :questions]))))))

(deftest markdown-images-map-round-trips-and-survives-updates
  (let [{:keys [db]} (fake/new-db)
        repository (repo/new-db-lesson-repository db)
        id (random-uuid)
        images {"assets/pic.png" "public/pic-1.png"
                "assets/ref%20pic.png" "public/pic-2.png"}]
    (lesson-repo/add-lesson repository (assoc (lesson id ["money"])
                                              :markdown-images images))
    (is (= images (:markdown-images (lesson-repo/find-lesson-by-id repository id))))
    (is (= images (:markdown-images (lesson-repo/find-lesson-by-slug repository "sound-money"))))
    (is (= images (:markdown-images (first (lesson-repo/list-lessons repository {})))))
    (lesson-repo/update-lesson repository id {:publish-at nil})
    (is (= images (:markdown-images (lesson-repo/find-lesson-by-id repository id))))))

(deftest find-lesson-by-slug-loads-quiz
  (let [{:keys [db]} (fake/new-db)
        repository (repo/new-db-lesson-repository db)
        id (random-uuid)]
    (lesson-repo/add-lesson repository (assoc (lesson id ["money"]) :quiz (sample-quiz)))
    (let [loaded (lesson-repo/find-lesson-by-slug repository "sound-money")]
      (is (false? (get-in loaded [:quiz :disabled])))
      (is (= 2 (count (get-in loaded [:quiz :questions])))))))
