(ns galt.groups.domain.use-cases.show-group-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.groups.domain.use-cases.show-group :refer [show-group-use-case]]
   [java-time.api :as jt]))

(def ^:private group-id #uuid "01a40000-0000-7000-8000-000000000001")
(def ^:private founder-id #uuid "01a40000-0000-7000-8000-000000000002")
(def ^:private admin-id #uuid "01a40000-0000-7000-8000-000000000003")
(def ^:private member-id #uuid "01a40000-0000-7000-8000-000000000004")
(def ^:private now (jt/local-date-time 2026 12 12 15 0))
(def ^:private deleted-at (jt/local-date-time 2026 12 12 14 0))

(defn- deps
  [group membership]
  {:find-group-by-id (fn [_] group)
   :find-location-by-id (fn [_] nil)
   :find-country-by-code (fn [_] nil)
   :find-membership-by-user (fn [_ _] membership)
   :list-members (fn [_] [])
   :list-events (fn [_] [])
   :locations-by-id (fn [_] [])})

(defn- show
  [group membership viewing-user-id]
  (show-group-use-case (deps group membership)
                       {:group-id group-id
                        :viewing-user-id viewing-user-id
                        :now now}))

(deftest the-founder-may-open-a-soft-deleted-group
  (let [group {:id group-id :name "Circle" :deleted-at deleted-at}
        [status result error] (show group
                                    {:user-id founder-id :group-id group-id
                                     :role :founder}
                                    founder-id)]
    (is (= :ok status))
    (is (nil? error))
    (is (= group (:group result)))))

(deftest everyone-else-gets-not-found-for-a-soft-deleted-group
  (let [group {:id group-id :name "Circle" :deleted-at deleted-at}]
    (doseq [[membership viewing-user-id]
            [[nil nil]
             [{:user-id admin-id :group-id group-id :role :admin} admin-id]
             [{:user-id member-id :group-id group-id :role :member} member-id]]]
      (let [[status result error] (show group membership viewing-user-id)]
        (is (= :error status) (pr-str membership))
        (is (nil? result))
        (is (= {:not-found true} error))))))

(deftest an-active-group-still-renders-for-everyone
  (let [group {:id group-id :name "Circle"}]
    (doseq [[membership viewing-user-id]
            [[nil nil]
             [{:user-id founder-id :group-id group-id :role :founder} founder-id]
             [{:user-id admin-id :group-id group-id :role :admin} admin-id]
             [{:user-id member-id :group-id group-id :role :member} member-id]]]
      (let [[status result error] (show group membership viewing-user-id)]
        (is (= :ok status) (pr-str membership))
        (is (= group (:group result)))
        (is (nil? error))))))

(deftest a-missing-group-is-not-found
  (let [[status result error] (show nil nil founder-id)]
    (is (= :error status))
    (is (nil? result))
    (is (= {:not-found true} error))))
