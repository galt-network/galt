(ns galt.connections.adapters.user-connections-migration-test
  (:require
   [clojure.java.io :as io]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]))

(defn- migration
  [direction]
  (slurp (io/resource (str "migrations/20261212130000-create-user-connections."
                           direction ".sql"))))

(deftest the-migration-creates-the-user-connections-table
  (let [sql (migration "up")]
    (testing "the table and its columns"
      (is (re-find #"(?i)create table user_connections" sql))
      (is (re-find #"(?i)requester_id uuid not null references users\(id\) on delete cascade" sql))
      (is (re-find #"(?i)addressee_id uuid not null references users\(id\) on delete cascade" sql))
      (is (re-find #"(?i)status text not null" sql))
      (is (re-find #"(?i)status in \('pending', 'accepted'\)" sql))
      (is (re-find #"(?i)created_at timestamp not null default current_timestamp" sql))
      (is (re-find #"(?i)updated_at timestamp not null default current_timestamp" sql)))
    (testing "a User cannot connect to themselves"
      (is (re-find #"(?i)check \(requester_id <> addressee_id\)" sql)))
    (testing "one row per unordered pair, whichever User initiated"
      (is (re-find #"(?i)create unique index user_connections_pair_key" sql))
      (is (re-find #"(?i)least\(requester_id, addressee_id\)" sql))
      (is (re-find #"(?i)greatest\(requester_id, addressee_id\)" sql)))
    (testing "lookup indexes for incoming requests and accepted Connections"
      (is (re-find #"(?i)create index user_connections_incoming_idx" sql))
      (is (re-find #"(?i)\(addressee_id, status, created_at\)" sql))
      (is (re-find #"(?i)create index user_connections_requester_idx" sql))
      (is (re-find #"(?i)\(requester_id, status, created_at\)" sql)))))

(deftest the-migration-is-reversible
  (is (re-find #"(?i)drop table if exists user_connections" (migration "down"))))
