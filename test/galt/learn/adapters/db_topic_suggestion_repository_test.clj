(ns galt.learn.adapters.db-topic-suggestion-repository-test
  (:require
   [clojure.test :refer [deftest is]]
   [galt.core.adapters.db-access :as db]
   [galt.learn.adapters.db-topic-suggestion-repository :as repo]
   [galt.learn.domain.topic-suggestion-repository :as topic-suggestion-repo])
  (:import
   (java.sql Timestamp)
   (java.time LocalDateTime)))

(def ^:private suggestion-id
  #uuid "01900000-0000-7000-8000-000000000001")

(defn- fake-db
  [rows]
  (reify db/DbAccess
    (query [_ _] rows)
    (query-one [_ _] (first rows))
    (in-transaction [_ f] (f (fn [_] rows)))))

(deftest lists-stored-suggestions-with-times-and-authors
  (let [created (Timestamp/valueOf "2026-12-08 10:30:00")
        rows [{:s/id suggestion-id
               :s/title "Sound money"
               :s/description "Why fixed-supply money matters."
               :s/created_at created
               :author_name "Alice"}]
        [suggestion] (topic-suggestion-repo/list-topic-suggestions
                      (repo/new-db-topic-suggestion-repository (fake-db rows)))]
    (is (= suggestion-id (:id suggestion)))
    (is (= "Sound money" (:title suggestion)))
    (is (= "Why fixed-supply money matters." (:description suggestion)))
    (is (= "Alice" (:author-name suggestion)))
    (is (= (LocalDateTime/of 2026 12 8 10 30) (:created-at suggestion)))))

(deftest maps-a-stored-suggestion-with-its-time
  (let [created (Timestamp/valueOf "2026-12-08 10:30:00")
        row {:learn_topic_suggestions/id suggestion-id
             :learn_topic_suggestions/user_id #uuid "11111111-1111-1111-1111-111111111111"
             :learn_topic_suggestions/title "Praxeology"
             :learn_topic_suggestions/description "The logic of human action."
             :learn_topic_suggestions/created_at created}
        suggestion (topic-suggestion-repo/add-topic-suggestion
                    (repo/new-db-topic-suggestion-repository (fake-db [row]))
                    {:id suggestion-id
                     :user-id #uuid "11111111-1111-1111-1111-111111111111"
                     :title "Praxeology"
                     :description "The logic of human action."})]
    (is (= "Praxeology" (:title suggestion)))
    (is (= (LocalDateTime/of 2026 12 8 10 30) (:created-at suggestion)))))
