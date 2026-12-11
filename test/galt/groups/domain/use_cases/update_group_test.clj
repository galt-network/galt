(ns galt.groups.domain.use-cases.update-group-test
  (:require
    [clojure.test :refer [deftest is testing]]
    [galt.groups.domain.use-cases.update-group :refer [update-group-use-case]]))

(def ^:private group-id #uuid "01a20000-0000-7000-8000-000000000001")
(def ^:private editor-id #uuid "01a20000-0000-7000-8000-000000000002")

(defn- stub-deps
  [& {:as overrides}]
  (merge {:find-group-by-id (fn [_] {:id group-id :name "Old" :location-id 5})
          :find-membership-by-user (fn [_ _] {:user-id editor-id :group-id group-id :role :founder})
          :update-group (fn [group] group)
          :add-location (fn [location] (assoc location :id 99))
          :update-location (fn [_location-id location] location)}
         overrides))

(defn- command
  [& {:as overrides}]
  (merge {:editor-id editor-id
          :group {:id group-id :name "New" :description "Updated" :avatar "public/new.png"}
          :location {:name "Tallinn" :latitude 59.4 :longitude 24.7 :country-code "EE" :city-id 1}}
         overrides))

(deftest founder-updates-group-and-existing-location
  (let [updated (atom nil)
        updated-location (atom nil)
        [status group] (update-group-use-case
                         (stub-deps :update-group (fn [g] (reset! updated g) g)
                                    :update-location (fn [location-id attributes]
                                                       (reset! updated-location [location-id attributes])))
                         (command))]
    (is (= :ok status))
    (is (= {:id group-id :name "New" :description "Updated" :avatar "public/new.png" :location-id 5}
           @updated))
    (is (= [5 {:name "Tallinn" :latitude 59.4 :longitude 24.7 :country-code "EE" :city-id 1}]
           @updated-location))
    (is (= 5 (:location-id group)))))

(deftest saving-without-a-location-clears-the-group-location
  (let [updated (atom nil)
        [status _] (update-group-use-case
                     (stub-deps :update-group (fn [g] (reset! updated g)))
                     (command :location {:name "" :latitude nil :longitude nil}))]
    (is (= :ok status))
    (is (nil? (:location-id @updated)))))

(deftest editing-a-group-without-a-location-creates-one
  (let [created (atom nil)
        [status _] (update-group-use-case
                     (stub-deps :find-group-by-id (fn [_] {:id group-id :name "Old"})
                                :add-location (fn [l] (reset! created l) (assoc l :id 99)))
                     (command))]
    (is (= :ok status))
    (is (= "Tallinn" (:name @created)))))

(deftest only-founders-and-admins-may-edit
  (let [called? (atom false)
        [status result] (update-group-use-case
                          (stub-deps :find-membership-by-user (fn [_ _] {:role :member})
                                     :update-group (fn [g] (reset! called? true) g))
                          (command))]
    (is (= :error status))
    (is (= "User is not allowed to edit this group" (:message result)))
    (is (false? @called?))))

(deftest editing-a-missing-group-is-an-error
  (let [[status result] (update-group-use-case
                          (stub-deps :find-group-by-id (fn [_] nil))
                          (command))]
    (is (= :error status))
    (is (= "Group not found" (:message result)))))
