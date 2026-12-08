(ns galt.users.adapters.db-user-repository-test
  (:require
   [clojure.test :refer [deftest is]]
   [galt.core.adapters.db-access :as db]
   [galt.users.adapters.db-user-repository :as db-repo]
   [galt.users.domain.user-repository :as repo]))

(defn- fake-db
  [rows]
  (reify db/DbAccess
    (query [_ _] rows)
    (query-one [_ _] (first rows))
    (in-transaction [_ callback] (callback (fn [_] rows)))))

(deftest list-users-returns-the-users-it-is-given
  (let [id #uuid "01900000-0000-7000-8000-000000000029"
        rows [{:users/id id :users/name "Ada"}]
        users (repo/list-users (db-repo/new-db-user-repository (fake-db rows))
                               {:query "Ada"})]
    (is (= [{:id id :name "Ada"}]
           (map #(select-keys % [:id :name]) users)))))
