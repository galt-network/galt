(ns galt.connections.adapters.db-connection-repository-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.connections.adapters.db-connection-repository :as db-repo]
   [galt.connections.domain.connection-repository :as repo]
   [galt.core.adapters.db-access :as db]
   [honey.sql :as sql]))

(def alice #uuid "01900000-0000-7000-8000-000000000101")
(def bob #uuid "01900000-0000-7000-8000-000000000102")

(defn- fake-db
  ([rows] (fake-db rows (atom [])))
  ([rows queries]
   (reify db/DbAccess
     (query [_ q]
       (swap! queries conj q)
       rows)
     (query-one [_ q]
       (swap! queries conj q)
       (first rows))
     (in-transaction [_ callback] (callback (fn [_] rows))))))

(defn- formatted
  [queries]
  (str/replace (first (sql/format (last @queries))) "\"" ""))

(defn- params
  [queries]
  (rest (sql/format (last @queries))))

(defn- repository [rows queries]
  (db-repo/new-db-connection-repository (fake-db rows queries)))

(deftest requesting-a-connection-inserts-pending-or-promotes-the-reverse-request
  (let [queries (atom [])]
    (repo/request-connection (repository [{:user_connections/requester_id alice
                                           :user_connections/addressee_id bob
                                           :user_connections/status "pending"
                                           :user_connections/note "Hello Bob! Let us connect."}]
                                         queries)
                             alice bob "Hello Bob! Let us connect.")
    (let [statement (formatted queries)]
      (testing "the insert"
        (is (re-find #"(?i)insert into user_connections" statement))
        (is (re-find #"(?i)\(requester_id, addressee_id, status, note\)" statement))
        (is (re-find #"(?i)values \(\?, \?, \?, \?\)" statement)))
      (testing "the canonical unordered pair is the conflict target"
        (is (re-find #"(?i)on conflict \(\(least\(requester_id, addressee_id\)\), \(greatest\(requester_id, addressee_id\)\)\)" statement)))
      (testing "a reverse pending request is promoted instead of duplicated and keeps its original note"
        (is (re-find #"(?i)do update set" statement))
        (is (re-find #"(?i)case when" statement))
        (is (re-find #"(?i)status = \?" statement))
        (is (re-find #"(?i)requester_id = excluded.addressee_id" statement))
        (is (re-find #"(?i)addressee_id = excluded.requester_id" statement))
        (is (re-find #"(?i)then \? else user_connections.status" statement))
        (is (not (re-find #"(?i)note\s*=" statement))))
      (testing "the resulting row is returned"
        (is (re-find #"(?i)returning \*" statement)))
      (is (= [alice bob "pending" "Hello Bob! Let us connect." "pending" "accepted" "pending"]
             (vec (params queries)))))))

(deftest finding-a-connection-uses-the-unordered-pair
  (let [queries (atom [])]
    (repo/find-connection (repository [] queries) alice bob)
    (let [statement (formatted queries)]
      (is (re-find #"(?i)least\(requester_id, addressee_id\) = least\(\?, \?\)" statement))
      (is (re-find #"(?i)greatest\(requester_id, addressee_id\) = greatest\(\?, \?\)" statement))
      (is (= [alice bob alice bob 1] (vec (params queries)))))))

(deftest accepting-updates-only-an-incoming-pending-request
  (let [queries (atom [])
        connection (repo/accept-connection (repository [{:user_connections/requester_id alice
                                                        :user_connections/addressee_id bob
                                                        :user_connections/status "accepted"}]
                                                       queries)
                                           alice bob)]
    (is (= :accepted (:status connection)))
    (let [statement (formatted queries)]
      (is (re-find #"(?i)update user_connections" statement))
      (is (re-find #"(?i)set status = \?, updated_at = current_timestamp" statement))
      (is (re-find #"(?i)requester_id = \?" statement))
      (is (re-find #"(?i)addressee_id = \?" statement))
      (is (re-find #"(?i)status = \?" statement))
      (is (re-find #"(?i)returning \*" statement))
      (is (= ["accepted" alice bob "pending"] (vec (params queries)))))))

(deftest denying-deletes-only-an-incoming-pending-request
  (let [queries (atom [])]
    (repo/deny-connection (repository [{:user_connections/requester_id alice
                                        :user_connections/addressee_id bob
                                        :user_connections/status "pending"}]
                                      queries)
                          alice bob)
    (let [statement (formatted queries)]
      (is (re-find #"(?i)delete from user_connections" statement))
      (is (re-find #"(?i)requester_id = \?" statement))
      (is (re-find #"(?i)addressee_id = \?" statement))
      (is (re-find #"(?i)status = \?" statement))
      (is (re-find #"(?i)returning \*" statement))
      (is (= [alice bob "pending"] (vec (params queries)))))))

(deftest bulk-actions-match-the-addressee-and-pending-status
  (testing "accept all"
    (let [queries (atom [])]
      (repo/accept-all-incoming (repository [] queries) bob)
      (let [statement (formatted queries)]
        (is (re-find #"(?i)update user_connections" statement))
        (is (re-find #"(?i)addressee_id = \?" statement))
        (is (re-find #"(?i)status = \?" statement))
        (is (re-find #"(?i)returning \*" statement))
        (is (= ["accepted" bob "pending"] (vec (params queries)))))))
  (testing "deny all"
    (let [queries (atom [])]
      (repo/deny-all-incoming (repository [] queries) bob)
      (let [statement (formatted queries)]
        (is (re-find #"(?i)delete from user_connections" statement))
        (is (re-find #"(?i)addressee_id = \?" statement))
        (is (re-find #"(?i)status = \?" statement))
        (is (= [bob "pending"] (vec (params queries))))))))

(deftest people-are-accepted-connections-of-the-profile-owner
  (let [queries (atom [])]
    (repo/list-people (repository [] queries)
                      {:user-id alice :viewer-id bob :query "Ada"
                       :common-only? true :limit 6 :offset 0})
    (let [statement (formatted queries)]
      (is (re-find #"(?i)from user_connections as connections" statement))
      (is (re-find #"(?i)join users" statement))
      (is (re-find #"(?i)connections.status = \?" statement))
      (is (re-find #"(?i)users.name ilike \?" statement))
      (is (re-find #"(?i)users.handle ilike \?" statement))
      (is (re-find #"(?i)exists" statement))
      (is (re-find #"(?i)viewer_connections" statement))
      (is (re-find #"(?i)order by lower\(users.name\) asc, users.id asc" statement))
      (is (re-find #"(?i)limit \? offset \?" statement))
      (is (every? (set (params queries)) ["%Ada%" "%Ada%" "accepted" alice bob]))
      (testing "the mutual flag is selected for signed-in viewers"
        (is (re-find #"(?i)as mutual" statement))))))

(deftest people-counts-use-the-same-filters
  (let [queries (atom [])]
    (repo/count-people (repository [{:total 2}] queries)
                       {:user-id alice :viewer-id bob :query "Ada" :common-only? true})
    (let [statement (formatted queries)]
      (is (re-find #"(?i)select count\(\*\) as total" statement))
      (is (re-find #"(?i)connections.status = \?" statement))
      (is (re-find #"(?i)users.name ilike \?" statement))
      (is (re-find #"(?i)exists" statement))
      (is (not (re-find #"(?i)limit" statement))))
    (is (= 2 (repo/count-people (repository [{:total 2}] queries)
                                {:user-id alice :viewer-id bob :query "Ada"
                                 :common-only? true})))))

(deftest people-on-an-own-profile-have-no-mutual-flag
  (let [queries (atom [])]
    (repo/list-people (repository [] queries) {:user-id alice :viewer-id alice
                                               :limit 6 :offset 0})
    (let [statement (formatted queries)]
      (is (not (re-find #"(?i)exists" statement)))
      (is (not (re-find #"(?i)as mutual" statement))))))

(deftest incoming-requests-join-the-requester
  (let [queries (atom [])]
    (repo/list-incoming-requests (repository [] queries)
                                 {:addressee-id bob :limit 3 :offset 0})
    (let [statement (formatted queries)]
      (is (re-find #"(?i)from user_connections" statement))
      (is (re-find #"(?i)join users" statement))
      (is (re-find #"(?i)user_connections.note" statement))
      (is (re-find #"(?i)user_connections.addressee_id = \?" statement))
      (is (re-find #"(?i)user_connections.status = \?" statement))
      (is (re-find #"(?i)order by user_connections.created_at desc" statement))
      (is (re-find #"(?i)limit \? offset \?" statement))
      (is (= [bob "pending" 3 0] (vec (params queries))))))
  (let [queries (atom [])
        repository (repository [{:total 5}] queries)]
    (is (= 5 (repo/count-incoming-requests repository bob)))
    (let [statement (formatted queries)]
      (is (re-find #"(?i)select count\(\*\) as total" statement))
      (is (re-find #"(?i)addressee_id = \?" statement))
      (is (re-find #"(?i)status = \?" statement)))))

(deftest a-connection-row-becomes-a-domain-connection
  (let [connection (db-repo/row->connection
                    {:user_connections/requester_id alice
                     :user_connections/addressee_id bob
                     :user_connections/status "pending"
                     :user_connections/note "Hello. I would like to connect with you"
                     :user_connections/created_at (java.sql.Timestamp/valueOf "2026-12-12 12:00:00")
                     :user_connections/updated_at (java.sql.Timestamp/valueOf "2026-12-12 12:00:00")})]
    (is (= alice (:requester-id connection)))
    (is (= bob (:addressee-id connection)))
    (is (= :pending (:status connection)))
    (is (= "Hello. I would like to connect with you" (:note connection)))
    (is (some? (:created-at connection)))))
