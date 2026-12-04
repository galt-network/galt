(ns galt.learn.adapters.db-learn-content-repository-test
  (:require [clojure.test :refer [deftest is]]
            [galt.core.adapters.db-access :as db]
            [galt.learn.adapters.db-learn-content-repository :as content-repo]
            [galt.learn.domain.module-repository :as mr]))

(defn- recording-db
  [writes tx?]
  (reify db/DbAccess
    (query [_ q]
      (when (and (not @tx?) (or (:delete-from q) (:insert-into q)))
        (swap! writes conj [:outside q]))
      q)
    (query-one [_ q] q)
    (in-transaction [_ cb]
      (reset! tx? true)
      (try
        (cb (fn [q] (swap! writes conj [:inside q]) q))
        (finally (reset! tx? false))))))

(deftest module-lesson-links-are-saved-in-a-transaction
  (let [writes (atom [])
        tx? (atom false)
        repo (content-repo/new-db-module-repository (recording-db writes tx?))]
    (mr/update-module repo (random-uuid) {:title "Sound Architecture"} [(random-uuid)])
    (is (not-any? #(= :outside (first %)) @writes))
    (is (= 2 (count (filter #(= :inside (first %)) @writes))))))
