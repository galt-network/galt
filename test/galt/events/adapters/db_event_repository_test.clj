(ns galt.events.adapters.db-event-repository-test
  (:require
   [clojure.test :refer [deftest is]]
   [galt.core.adapters.db-access :as db]
   [galt.events.adapters.db-event-repository :as db-repo]
   [galt.events.domain.event-repository :as repo]
   [honey.sql :as sql])
  (:import
   (java.sql Timestamp)))

(def ^:private event-id
  #uuid "01900000-0000-7000-8000-000000000001")

(def ^:private user-id
  #uuid "01900000-0000-7000-8000-000000000002")

(def ^:private rsvp-id
  #uuid "01900000-0000-7000-8000-000000000003")

(defn- fake-db
  [queries rows]
  (reify db/DbAccess
    (query [_ q]
      (swap! queries conj q)
      rows)
    (query-one [_ q]
      (swap! queries conj q)
      (first rows))
    (in-transaction [_ callback]
      (callback (fn [_] rows)))))

(defn- recorded-sql
  [queries]
  (first (sql/format (last @queries))))

(deftest saving-an-rsvp-upserts-one-row-per-user-and-event
  (let [queries (atom [])
        repository (db-repo/new-db-event-repository (fake-db queries []))]
    (repo/save-rsvp repository {:event-id event-id
                                :user-id user-id
                                :companions 3})
    (let [statement (recorded-sql queries)]
      (is (re-find #"(?i)insert into event_rsvps" statement))
      (is (re-find #"(?i)on conflict \(event_id, user_id\)" statement))
      (is (re-find #"(?i)do update set companions" statement))
      (is (re-find #"(?i)updated_at = current_timestamp" statement))
      (is (re-find #"(?i)returning \*" statement)))))

(deftest saving-an-rsvp-returns-the-stored-row
  (let [created (Timestamp/valueOf "2026-12-10 12:00:00")
        row {:event_rsvps/id rsvp-id
             :event_rsvps/event_id event-id
             :event_rsvps/user_id user-id
             :event_rsvps/companions 3
             :event_rsvps/created_at created
             :event_rsvps/updated_at created}
        repository (db-repo/new-db-event-repository (fake-db (atom []) [row]))
        rsvp (repo/save-rsvp repository {:event-id event-id
                                         :user-id user-id
                                         :companions 3})]
    (is (= {:id rsvp-id
            :event-id event-id
            :user-id user-id
            :companions 3}
           (select-keys rsvp [:id :event-id :user-id :companions])))
    (is (= (.toLocalDateTime created) (:created-at rsvp)))))

(deftest canceling-an-rsvp-deletes-the-users-row
  (let [queries (atom [])
        repository (db-repo/new-db-event-repository (fake-db queries []))]
    (repo/cancel-rsvp repository event-id user-id)
    (let [statement (recorded-sql queries)]
      (is (re-find #"(?i)delete from event_rsvps" statement))
      (is (re-find #"(?i)event_id = \?" statement))
      (is (re-find #"(?i)user_id = \?" statement)))))

(deftest finding-an-rsvp-is-scoped-to-the-user-and-event
  (let [queries (atom [])
        repository (db-repo/new-db-event-repository (fake-db queries []))]
    (repo/find-rsvp repository event-id user-id)
    (let [statement (recorded-sql queries)]
      (is (re-find #"(?i)select \* from event_rsvps" statement))
      (is (re-find #"(?i)event_id = \?" statement))
      (is (re-find #"(?i)user_id = \?" statement))
      (is (re-find #"(?i)limit \?" statement)))))

(deftest the-going-count-sums-every-rsvp-and-its-companions
  (let [queries (atom [])
        repository (db-repo/new-db-event-repository (fake-db queries [{:going 12}]))]
    (is (= 12 (repo/count-going repository event-id)))
    (let [statement (recorded-sql queries)]
      (is (re-find #"(?i)coalesce\(sum\(\? \+ companions\), \?\)" statement))
      (is (re-find #"(?i)from event_rsvps" statement))
      (is (re-find #"(?i)event_id = \?" statement)))))

(deftest the-going-count-is-zero-without-any-rsvp
  (let [repository (db-repo/new-db-event-repository (fake-db (atom []) []))]
    (is (= 0 (repo/count-going repository event-id)))))
