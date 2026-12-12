(ns galt.groups.adapters.db-group-invitation-repository-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.core.adapters.db-access :as db]
   [galt.groups.adapters.db-group-invitation-repository :as repo]
   [galt.groups.domain.group-invitation-repository :as protocol]
   [honey.sql :as sql]))

(def alice #uuid "01900000-0000-7000-8000-000000000101")
(def bob #uuid "01900000-0000-7000-8000-000000000102")
(def founder #uuid "01900000-0000-7000-8000-000000000301")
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

(deftest an-invitation-is-idempotent-per-group-and-user
  (let [queries (atom [])
        repository (repo/new-group-invitation-repository
                    (fake-db [{:group_invitations/group_id group-id
                               :group_invitations/user_id alice
                               :group_invitations/inviter_id founder}]
                             queries))
        invitation (protocol/add-invitation repository group-id alice founder)
        statement (formatted queries)
        params (rest (executed-sql queries))]
    (testing "the invitation is inserted for the Group, User and inviter"
      (is (re-find #"(?i)insert into group_invitations" statement))
      (is (some #{group-id} params))
      (is (some #{alice} params))
      (is (some #{founder} params)))
    (testing "a repeated invitation is a no-op"
      (is (re-find #"(?i)on conflict \(group_id, user_id\)" statement))
      (is (re-find #"(?i)do nothing" statement)))
    (testing "the stored invitation is returned"
      (is (= group-id (:group-id invitation)))
      (is (= alice (:user-id invitation)))
      (is (= founder (:inviter-id invitation)))
      (is (record? invitation)))))

(deftest finding-an-invitation-reads-the-single-row
  (let [queries (atom [])
        repository (repo/new-group-invitation-repository
                    (fake-db [{:group_invitations/group_id group-id
                               :group_invitations/user_id alice
                               :group_invitations/inviter_id founder}]
                             queries))
        found (protocol/find-invitation repository group-id alice)
        statement (formatted queries)]
    (is (= group-id (:group-id found)))
    (is (= alice (:user-id found)))
    (is (record? found))
    (is (re-find #"(?i)from group_invitations" statement))
    (is (re-find #"(?i)group_id = \?" statement))
    (is (re-find #"(?i)user_id = \?" statement))))

(deftest deleting-an-invitation-targets-the-group-and-user
  (let [queries (atom [])
        repository (repo/new-group-invitation-repository (fake-db [] queries))]
    (protocol/delete-invitation repository group-id bob)
    (let [statement (formatted queries)
          params (rest (executed-sql queries))]
      (is (re-find #"(?i)delete from group_invitations" statement))
      (is (some #{group-id} params))
      (is (some #{bob} params)))))

(deftest listing-pending-invitations-carries-the-invitee-identity
  (let [queries (atom [])
        created-at (java.sql.Timestamp/valueOf "2026-12-12 16:00:00")
        repository (repo/new-group-invitation-repository
                    (fake-db [{:users/id alice
                               :users/name "Ada Lovelace"
                               :users/handle "AdaLovelace"
                               :users/avatar "users/ada.png"
                               :invited_at created-at}]
                             queries))
        invitations (protocol/list-invitations repository group-id)
        statement (formatted queries)]
    (is (= [{:id alice
             :name "Ada Lovelace"
             :handle "AdaLovelace"
             :avatar "users/ada.png"
             :invited-at (java.time.LocalDateTime/of 2026 12 12 16 0)}]
           invitations))
    (testing "the query joins Users to the pending invitations of one Group"
      (is (re-find #"(?i)from group_invitations" statement))
      (is (re-find #"(?i)join users" statement))
      (is (re-find #"(?i)group_invitations\.group_id = \?" statement))
      (is (re-find #"(?i)order by group_invitations\.created_at" statement)))))
