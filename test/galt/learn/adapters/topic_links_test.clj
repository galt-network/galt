(ns galt.learn.adapters.topic-links-test
  (:require [clojure.test :refer [deftest is]]
            [galt.learn.adapters.topic-links :as topic-links]))

(deftest save-links-uses-the-id-next-jdbc-returns
  (let [queries (atom [])
        q (fn [query]
            (swap! queries conj query)
            (when (= :learn_topics (first (:insert-into query)))
              [{:learn_topics/id 7}]))]
    (topic-links/save-topic-links! q :lesson (random-uuid) ["austrian econ"])
    (is (= 7 (-> @queries last :values first :topic_id)))))

(deftest topics-by-item-reads-qualified-next-jdbc-keys
  (let [id (random-uuid)
        q (fn [_]
            [{:learn_lesson_topics/lesson_id id
              :learn_topics/topic_name "austrian econ"}
             {:learn_lesson_topics/lesson_id id
              :learn_topics/topic_name "praxeology"}])]
    (is (= {id ["austrian econ" "praxeology"]}
           (topic-links/topics-by-item q :lesson [id])))))
