(ns galt.groups.adapters.group-join-requests-migration-test
  (:require
   [clojure.java.io :as io]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]))

(defn- migration
  [direction]
  (slurp (io/resource (str "migrations/20261212150000-create-group-join-requests."
                           direction ".sql"))))

(deftest the-migration-creates-the-group-join-requests-table
  (let [sql (migration "up")]
    (testing "the table is scoped to one request per Group and User"
      (is (re-find #"(?i)create table group_join_requests" sql))
      (is (re-find #"(?i)group_id uuid not null references groups\(id\) on delete cascade" sql))
      (is (re-find #"(?i)user_id uuid not null references users\(id\) on delete cascade" sql))
      (is (re-find #"(?i)primary key \(group_id, user_id\)" sql)))
    (testing "requests carry the time they were made"
      (is (re-find #"(?i)created_at timestamp not null default current_timestamp" sql)))
    (testing "the Group's pending requests are indexed by age"
      (is (re-find #"(?i)create index group_join_requests_group_idx" sql))
      (is (re-find #"(?i)\(group_id, created_at\)" sql)))))

(deftest the-migration-is-reversible
  (is (re-find #"(?i)drop table if exists group_join_requests" (migration "down"))))
