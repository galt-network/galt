(ns galt.groups.adapters.db-group-join-request-repository-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.core.adapters.db-access :as db]
   [galt.groups.adapters.db-group-join-request-repository :as repo]
   [galt.groups.domain.group-join-request-repository :as protocol]
   [honey.sql :as sql]))

(def alice #uuid "01900000-0000-7000-8000-000000000101")
(def bob #uuid "01900000-0000-7000-8000-000000000102")
(def group-id #uuid "01900000-0000-7000-8000-000000000201")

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

(defn- executed-sql
  [queries]
  (sql/format (last @queries)))

(defn- formatted
  [queries]
  (first (executed-sql queries)))

(deftest a-join-request-is-idempotent-per-group-and-user
  (let [queries (atom [])
        repository (repo/new-group-join-request-repository
                    (fake-db [{:group_join_requests/group_id group-id
                               :group_join_requests/user_id alice}]
                             queries))]
    (protocol/add-join-request repository group-id alice)
    (let [statement (formatted queries)
          params (rest (executed-sql queries))]
      (testing "the request is inserted for the Group and User"
        (is (re-find #"(?i)insert into group_join_requests" statement))
        (is (some #{group-id} params))
        (is (some #{alice} params)))
      (testing "a repeated request is a no-op"
        (is (re-find #"(?i)on conflict \(group_id, user_id\)" statement))
        (is (re-find #"(?i)do nothing" statement))))))

(deftest finding-a-join-request-reads-the-single-row
  (let [queries (atom [])
        repository (repo/new-group-join-request-repository
                    (fake-db [{:group_join_requests/group_id group-id
                               :group_join_requests/user_id alice}]
                             queries))
        found (protocol/find-join-request repository group-id alice)
        statement (formatted queries)]
    (is (= group-id (:group-id found)))
    (is (= alice (:user-id found)))
    (is (record? found))
    (is (re-find #"(?i)from group_join_requests" statement))
    (is (re-find #"(?i)group_id = \?" statement))
    (is (re-find #"(?i)user_id = \?" statement))))

(deftest deleting-a-join-request-targets-the-group-and-user
  (let [queries (atom [])
        repository (repo/new-group-join-request-repository (fake-db [] queries))]
    (protocol/delete-join-request repository group-id bob)
    (let [statement (formatted queries)
          params (rest (executed-sql queries))]
      (is (re-find #"(?i)delete from group_join_requests" statement))
      (is (some #{group-id} params))
      (is (some #{bob} params)))))

(deftest listing-pending-requests-carries-the-requester-identity
  (let [queries (atom [])
        created-at (java.sql.Timestamp/valueOf "2026-12-12 15:00:00")
        repository (repo/new-group-join-request-repository
                    (fake-db [{:users/id alice
                               :users/name "Ada Lovelace"
                               :users/handle "AdaLovelace"
                               :users/avatar "users/ada.png"
                               :requested_at created-at}]
                             queries))
        requests (protocol/list-join-requests repository group-id)
        statement (formatted queries)]
    (is (= [{:id alice
             :name "Ada Lovelace"
             :handle "AdaLovelace"
             :avatar "users/ada.png"
             :requested-at (java.time.LocalDateTime/of 2026 12 12 15 0)}]
           requests))
    (testing "the query joins Users to the pending requests of one Group"
      (is (re-find #"(?i)from group_join_requests" statement))
      (is (re-find #"(?i)join users" statement))
      (is (re-find #"(?i)group_join_requests\.group_id = \?" statement))
      (is (re-find #"(?i)order by group_join_requests\.created_at" statement)))))
