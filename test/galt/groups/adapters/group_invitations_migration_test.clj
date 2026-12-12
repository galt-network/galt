(ns galt.groups.adapters.group-invitations-migration-test
  (:require
   [clojure.java.io :as io]
   [clojure.test :refer [deftest is testing]]))

(defn- migration
  [direction]
  (slurp (io/resource (str "migrations/20261212160000-create-group-invitations."
                           direction ".sql"))))

(deftest the-migration-creates-the-group-invitations-table
  (let [sql (migration "up")]
    (testing "the invitation is scoped to one per Group and User"
      (is (re-find #"(?i)create table group_invitations" sql))
      (is (re-find #"(?i)group_id uuid not null references groups\(id\) on delete cascade" sql))
      (is (re-find #"(?i)user_id uuid not null references users\(id\) on delete cascade" sql))
      (is (re-find #"(?i)primary key \(group_id, user_id\)" sql)))
    (testing "the invitation records who sent it"
      (is (re-find #"(?i)inviter_id uuid not null references users\(id\) on delete cascade" sql)))
    (testing "invitations carry the time they were made"
      (is (re-find #"(?i)created_at timestamp not null default current_timestamp" sql)))
    (testing "invitations are indexed by invitee and by Group age"
      (is (re-find #"(?i)create index group_invitations_user_idx" sql))
      (is (re-find #"(?i)create index group_invitations_group_idx" sql))
      (is (re-find #"(?i)\(group_id, created_at\)" sql)))))

(deftest the-migration-is-reversible
  (is (re-find #"(?i)drop table if exists group_invitations" (migration "down"))))
