(ns galt.users.adapters.db-user-repository-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.core.adapters.db-access :as db]
   [galt.users.adapters.db-user-repository :as db-repo]
   [galt.users.domain.user-repository :as repo]
   [honey.sql :as sql]))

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

(deftest list-users-returns-the-users-it-is-given
  (let [id #uuid "01900000-0000-7000-8000-000000000029"
        rows [{:users/id id :users/name "Ada"}]
        users (repo/list-users (db-repo/new-db-user-repository (fake-db rows))
                               {:query "Ada"})]
    (is (= [{:id id :name "Ada"}]
           (map #(select-keys % [:id :name]) users)))))

(deftest a-row-handle-becomes-a-user-handle
  (let [id #uuid "01900000-0000-7000-8000-000000000030"
        user (db-repo/row->user {:users/id id
                                 :users/name "Ada"
                                 :users/handle "SpotlessSource"})]
    (is (= "SpotlessSource" (:handle user)))
    (is (not (contains? user :slug)))))

(deftest finding-a-user-by-handle-ignores-case
  (let [queries (atom [])
        id #uuid "01900000-0000-7000-8000-000000000031"
        repository (db-repo/new-db-user-repository
                    (fake-db [{:users/id id :users/name "Ada" :users/handle "SpotlessSource"}]
                             queries))
        user (repo/find-user-by-handle repository "spotlesssource")
        statement (formatted queries)]
    (is (= id (:id user)))
    (is (re-find #"(?i)lower\(handle\) = lower\(\?\)" statement))
    (is (re-find #"(?i)handle is not null" statement))
    (is (re-find #"(?i)deleted_at is null" statement))
    (is (= "spotlesssource" (second (executed-sql queries))))))

(deftest a-handle-lookup-can-exclude-the-user-being-edited
  (let [queries (atom [])
        id #uuid "01900000-0000-7000-8000-000000000035"
        repository (db-repo/new-db-user-repository (fake-db [] queries))]
    (repo/find-user-by-handle repository "SpotlessSource" id)
    (let [[statement & params] (executed-sql queries)]
      (is (re-find #"(?i)id <> \?" statement))
      (is (= ["SpotlessSource" id 1] params)))))

(deftest handle-availability-is-case-insensitive
  (let [queries (atom [])
        repository (db-repo/new-db-user-repository (fake-db [] queries))]
    (is (true? (repo/handle-available? repository "SpotlessSource")))
    (let [statement (formatted queries)]
      (is (re-find #"(?i)from users" statement))
      (is (re-find #"(?i)lower\(handle\) = lower\(\?\)" statement))
      (is (re-find #"(?i)handle is not null" statement))
      (is (re-find #"(?i)deleted_at is null" statement))
      (is (re-find #"(?i)limit \?" statement)))))

(deftest handle-availability-can-exclude-the-user-being-edited
  (let [queries (atom [])
        id #uuid "01900000-0000-7000-8000-000000000032"
        repository (db-repo/new-db-user-repository (fake-db [] queries))]
    (is (true? (repo/handle-available? repository "SpotlessSource" id)))
    (let [[statement & params] (executed-sql queries)]
      (is (re-find #"(?i)id <> \?" statement))
      (is (= ["SpotlessSource" id 1] params)))))

(deftest handle-availability-is-false-when-another-user-has-the-handle
  (let [repository (db-repo/new-db-user-repository
                    (fake-db [{:users/id #uuid "01900000-0000-7000-8000-000000000033"}]))]
    (is (false? (repo/handle-available? repository "SpotlessSource")))))

(deftest adding-and-updating-a-user-writes-the-handle-column
  (testing "insert"
    (let [queries (atom [])
          repository (db-repo/new-db-user-repository (fake-db [] queries))]
      (repo/add-user repository {:id #uuid "01900000-0000-7000-8000-000000000034"
                                 :name "Ada"
                                 :handle "SpotlessSource"})
      (let [[statement] (executed-sql queries)]
        (is (re-find #"(?i)insert into users" statement))
        (is (re-find #"(?i)handle" statement)))))
  (testing "update"
    (let [queries (atom [])
          repository (db-repo/new-db-user-repository (fake-db [] queries))]
      (repo/update-user repository #uuid "01900000-0000-7000-8000-000000000034"
                        {:handle "SpotlessSource"})
      (let [[statement] (executed-sql queries)]
        (is (re-find #"(?i)update users set handle = \?" statement))))))

(deftest a-profile-lookup-ignores-deleted-users
  (let [queries (atom [])
        repository (db-repo/new-db-user-repository (fake-db [] queries))]
    (repo/find-user-by-id repository #uuid "01900000-0000-7000-8000-000000000036")
    (let [[statement & params] (executed-sql queries)]
      (is (re-find #"(?i)deleted_at is null" statement))
      (is (re-find #"(?i)id = \?" statement))
      (is (= [#uuid "01900000-0000-7000-8000-000000000036" 1] params)))))

(defn- throwing-db
  [exception]
  (reify db/DbAccess
    (query [_ _] (throw exception))
    (query-one [_ _] (throw exception))
    (in-transaction [_ _] (throw exception))))

(defn- handle-conflict-exception
  []
  (java.sql.SQLException.
   "duplicate key value violates unique constraint \"users_handle_lower_key\""
   "23505"))

(deftest a-handle-unique-conflict-becomes-a-domain-marker
  (let [id #uuid "01900000-0000-7000-8000-000000000037"]
    (testing "insert"
      (is (= repo/handle-conflict
             (repo/add-user (db-repo/new-db-user-repository
                             (throwing-db (handle-conflict-exception)))
                            {:id id :handle "SpotlessSource"}))))
    (testing "update"
      (is (= repo/handle-conflict
             (repo/update-user (db-repo/new-db-user-repository
                                (throwing-db (handle-conflict-exception)))
                               id {:handle "SpotlessSource"}))))
    (testing "a wrapped driver exception is still recognised"
      (is (= repo/handle-conflict
             (repo/update-user (db-repo/new-db-user-repository
                                (throwing-db (ex-info "wrapped" {}
                                                      (handle-conflict-exception))))
                               id {:handle "SpotlessSource"}))))))

(deftest another-unique-violation-is-not-a-handle-conflict
  (let [id #uuid "01900000-0000-7000-8000-000000000038"
        exception (java.sql.SQLException.
                   "duplicate key value violates unique constraint \"users_pkey\""
                   "23505")
        repository (db-repo/new-db-user-repository (throwing-db exception))]
    (is (thrown? java.sql.SQLException
                 (repo/update-user repository id {:handle "SpotlessSource"})))
    (is (thrown? java.sql.SQLException
                 (repo/add-user repository {:id id})))))

(deftest invitation-search-matches-name-or-handle-among-non-members
  (let [queries (atom [])
        id #uuid "01900000-0000-7000-8000-000000000039"
        group-id #uuid "01900000-0000-7000-8000-000000000201"
        repository (db-repo/new-db-user-repository
                    (fake-db [{:users/id id
                               :users/name "Kurt Godel"
                               :users/handle "KurtGodel"}]
                             queries))
        users (repo/search-users-for-invitation repository group-id "  @Kurt ")]
    (is (= [id] (map :id users)))
    (let [[statement & params] (executed-sql queries)]
      (testing "Users match by name or Handle, case-insensitively"
        (is (re-find #"(?i)from users" statement))
        (is (re-find #"(?i)\(users\.name ilike \?\) or \(users\.handle ilike \?\)" statement))
        (is (= ["%Kurt%" "%Kurt%"] (take 2 params))))
      (testing "Members of the Group and deleted Users are excluded"
        (is (re-find #"(?i)not exists" statement))
        (is (re-find #"(?i)from group_memberships" statement))
        (is (re-find #"(?i)memberships\.group_id = \?" statement))
        (is (some #{group-id} params))
        (is (re-find #"(?i)users\.deleted_at is null" statement)))
      (testing "at most ten candidates are returned"
        (is (re-find #"(?i)limit \?" statement))
        (is (= 10 (last params)))))))

(deftest clearing-a-users-avatar-and-location-writes-null
  (let [queries (atom [])
        id #uuid "01900000-0000-7000-8000-000000000036"
        repository (db-repo/new-db-user-repository (fake-db [] queries))]
    (repo/update-user repository id {:name "Ada"
                                     :avatar nil
                                     :location-id nil})
    (let [[statement & params] (executed-sql queries)]
      (is (re-find #"(?i)avatar = NULL" statement))
      (is (re-find #"(?i)location_id = NULL" statement))
      (is (re-find #"(?i)name = \?" statement))
      (is (= ["Ada" id] params)))))
