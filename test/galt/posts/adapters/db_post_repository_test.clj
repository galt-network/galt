(ns galt.posts.adapters.db-post-repository-test
  (:require
   [clojure.test :refer [deftest is]]
   [galt.core.adapters.db-access :as db]
   [galt.posts.adapters.db-post-repository :as db-repo]
   [galt.posts.domain.post-repository :as repo]
   [honey.sql :as sql]))

(defn- fake-db
  [queries]
  (reify db/DbAccess
    (query [_ q] (swap! queries conj q) [])
    (query-one [_ q] (swap! queries conj q) nil)
    (in-transaction [_ callback] (callback (fn [_] [])))))

(defn- statements
  [queries]
  (mapv #(first (sql/format %)) @queries))

(deftest post-queries-join-the-author-handle
  (let [queries (atom [])
        repository (db-repo/new-db-post-repository (fake-db queries))]
    (repo/get-post repository #uuid "01900000-0000-7000-8000-000000000040")
    (repo/list-posts repository {})
    (let [[get-sql list-sql] (statements queries)]
      (doseq [statement [get-sql list-sql]]
        (is (re-find #"users\.handle" statement))
        (is (not (re-find #"users\.slug" statement)))))))
