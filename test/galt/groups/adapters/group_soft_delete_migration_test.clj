(ns galt.groups.adapters.group-soft-delete-migration-test
  (:require
   [clojure.java.io :as io]
   [clojure.test :refer [deftest is testing]]))

(defn- migration
  [direction]
  (slurp (io/resource (str "migrations/20261212170000-add-group-deleted-at."
                           direction ".sql"))))

(deftest the-migration-adds-a-nullable-soft-delete-timestamp
  (let [sql (migration "up")]
    (is (re-find #"(?i)alter table groups" sql))
    (is (re-find #"(?i)add column deleted_at timestamp" sql))
    (testing "NULL means active"
      (is (not (re-find #"(?i)deleted_at timestamp not null" sql))))))

(deftest the-migration-is-reversible
  (is (re-find #"(?i)alter table groups drop column if exists deleted_at"
               (migration "down"))))
