(ns galt.groups.domain.use-cases.update-group-test
  (:require
    [clojure.test :refer [deftest is testing]]
    [galt.groups.domain.entities.group :as group]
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
        [status result errors] (update-group-use-case
                                 (stub-deps :find-membership-by-user (fn [_ _] {:role :member})
                                            :update-group (fn [g] (reset! called? true) g))
                                 (command))]
    (is (= :error status))
    (is (nil? result))
    (is (:forbidden errors))
    (is (false? @called?))))

(deftest editing-a-missing-group-is-an-error
  (let [[status result errors] (update-group-use-case
                                 (stub-deps :find-group-by-id (fn [_] nil))
                                 (command))]
    (is (= :error status))
    (is (nil? result))
    (is (:not-found errors))))

(deftest the-founder-may-update-a-soft-deleted-group
  (let [updated (atom nil)
        [status _] (update-group-use-case
                     (stub-deps :find-group-by-id
                                (fn [_] {:id group-id :name "Old"
                                         :deleted-at (java.time.LocalDateTime/of
                                                      2026 12 12 14 0)})
                                :update-group (fn [g] (reset! updated g) g))
                     (command))]
    (is (= :ok status))
    (is (= "New" (:name @updated)))))

(deftest soft-deleted-groups-are-not-found-for-non-founders
  (doseq [role [:admin :member nil]]
    (let [called? (atom false)
          [status result errors] (update-group-use-case
                                   (stub-deps :find-group-by-id
                                              (fn [_] {:id group-id :name "Old"
                                                       :deleted-at (java.time.LocalDateTime/of
                                                                    2026 12 12 14 0)})
                                              :find-membership-by-user
                                              (fn [_ _] (when role {:role role}))
                                              :update-group
                                              (fn [g] (reset! called? true) g))
                                   (command))]
      (is (= :error status) (pr-str role))
      (is (nil? result))
      (is (:not-found errors))
      (is (false? @called?)))))

(deftest a-group-name-is-trimmed-before-saving
  (let [updated (atom nil)
        [status _] (update-group-use-case
                     (stub-deps :update-group (fn [g] (reset! updated g)))
                     (command :group {:id group-id
                                      :name "  New  "
                                      :description "  Updated  "}))]
    (is (= :ok status))
    (is (= "New" (:name @updated)))
    (is (= "Updated" (:description @updated)))))

(deftest a-group-name-must-be-three-to-sixty-four-characters
  (doseq [name ["ab" "  ab  " "" nil (apply str (repeat 65 "a"))]]
    (let [called? (atom false)
          [status result errors] (update-group-use-case
                                   (stub-deps :update-group (fn [_] (reset! called? true)))
                                   (command :group {:id group-id
                                                    :name name
                                                    :description "Updated"}))]
      (is (= :error status) (pr-str name))
      (is (nil? result))
      (is (= [group/name-length-error] errors))
      (is (false? @called?)))))

(deftest a-group-description-is-optional-markdown
  (let [updated (atom nil)
        [status _] (update-group-use-case
                     (stub-deps :update-group (fn [g] (reset! updated g)))
                     (command :group {:id group-id :name "New" :description nil}))]
    (is (= :ok status))
    (is (= "" (:description @updated))))
  (let [updated (atom nil)]
    (update-group-use-case
      (stub-deps :update-group (fn [g] (reset! updated g)))
      (command :group {:id group-id :name "New"}))
    (is (= "" (:description @updated))))
  (let [updated (atom nil)]
    (update-group-use-case
      (stub-deps :update-group (fn [g] (reset! updated g)))
      (command :group {:id group-id :name "New" :description "  A short note.  "}))
    (is (= "A short note." (:description @updated)))))

(deftest updating-without-an-avatar-preserves-the-existing-one
  (doseq [avatar [nil "" "   "]]
    (let [updated (atom nil)
          [status _] (update-group-use-case
                       (stub-deps :find-group-by-id (fn [_] {:id group-id
                                                             :name "Old"
                                                             :avatar "groups/old.png"
                                                             :location-id 5})
                                  :update-group (fn [g] (reset! updated g)))
                       (command :group {:id group-id
                                        :name "New"
                                        :description "Updated"
                                        :avatar avatar}))]
      (is (= :ok status) (pr-str avatar))
      (is (= "groups/old.png" (:avatar @updated)))))
  (let [updated (atom nil)]
    (update-group-use-case
      (stub-deps :find-group-by-id (fn [_] {:id group-id
                                            :name "Old"
                                            :avatar "groups/old.png"
                                            :location-id 5})
                 :update-group (fn [g] (reset! updated g)))
      (command :group {:id group-id :name "New" :description "Updated"}))
    (is (= "groups/old.png" (:avatar @updated)))))

(deftest a-new-avatar-replaces-the-existing-one
  (let [updated (atom nil)
        [status _] (update-group-use-case
                     (stub-deps :find-group-by-id (fn [_] {:id group-id
                                                           :name "Old"
                                                           :avatar "groups/old.png"
                                                           :location-id 5})
                                :update-group (fn [g] (reset! updated g)))
                     (command :group {:id group-id
                                      :name "New"
                                      :description "Updated"
                                      :avatar "groups/new.png"}))]
    (is (= :ok status))
    (is (= "groups/new.png" (:avatar @updated)))))

(deftest returns-the-group-returned-by-the-repository
  (let [[status result] (update-group-use-case
                          (stub-deps :update-group (fn [g] (assoc g :avatar "groups/saved.png")))
                          (command :group {:id group-id :name "New" :description "Updated"}))]
    (is (= :ok status))
    (is (= "groups/saved.png" (:avatar result)))))

(deftest a-group-name-is-globally-unique-on-update
  (let [called? (atom false)
        other-id #uuid "01a20000-0000-7000-8000-000000000009"]
    (testing "another Group already uses the name"
      (let [[status result errors] (update-group-use-case
                                     (stub-deps
                                       :list-groups (fn [{:keys [name]}]
                                                      (when (= "Taken" name)
                                                        [{:id other-id :name "Taken"}]))
                                       :update-group (fn [g] (reset! called? true) g))
                                     (command :group {:id group-id
                                                      :name "  Taken  "
                                                      :description "Updated"}))]
        (is (= :error status))
        (is (nil? result))
        (is (= [group/duplicate-name-error] errors))
        (is (false? @called?))))
    (testing "the Group itself does not count as a duplicate"
      (let [[status _] (update-group-use-case
                         (stub-deps
                           :list-groups (fn [{:keys [name]}]
                                          (when (= "Old" name)
                                            [{:id group-id :name "Old"}])))
                         (command :group {:id group-id
                                          :name "Old"
                                          :description "Updated"}))]
        (is (= :ok status))))))

(deftest a-soft-deleted-groups-name-is-still-taken-on-update
  (let [called? (atom false)
        queried (atom nil)
        other-id #uuid "01a20000-0000-7000-8000-000000000009"
        [status result errors] (update-group-use-case
                                 (stub-deps
                                   :list-groups (fn [params]
                                                  (reset! queried params)
                                                  (when (:include-deleted? params)
                                                    [{:id other-id
                                                      :name (:name params)
                                                      :deleted-at (java.time.LocalDateTime/of
                                                                   2026 12 12 14 0)}]))
                                   :update-group (fn [g] (reset! called? true) g))
                                 (command :group {:id group-id
                                                  :name "Taken"
                                                  :description "Updated"}))]
    (is (= :error status))
    (is (nil? result))
    (is (= [group/duplicate-name-error] errors))
    (is (true? (:include-deleted? @queried)))
    (is (false? @called?))))

(deftest a-successful-update-returns-a-three-element-tuple
  (let [[status result errors] (update-group-use-case (stub-deps) (command))]
    (is (= :ok status))
    (is (some? result))
    (is (nil? errors))))
