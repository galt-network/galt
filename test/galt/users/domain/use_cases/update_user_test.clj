(ns galt.users.domain.use-cases.update-user-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.users.domain.profile :as profile]
   [galt.users.domain.use-cases.update-user :as update-user]))

(def ^:private user-id
  #uuid "01900000-0000-7000-8000-000000000055")

(def ^:private location-params
  {:country-code "EE"
   :city-id "42"
   :location-name "Tartu"
   :latitude "58.3776"
   :longitude "26.7290"})

(defn- harness
  [overrides]
  (let [calls (atom [])
        record! (fn [kind value] (swap! calls conj [kind value]))
        deps (merge
              {:find-user-by-id (fn [id]
                                  (record! :find id)
                                  {:id id :location-id nil})
               :update-user (fn [id attributes]
                              (record! :update [id attributes])
                              {:id id})
               :add-location (fn [location]
                               (record! :add-location location)
                               {:id 11})
               :update-location (fn [id location]
                                  (record! :update-location [id location])
                                  {:id id})
               :resolve-location (fn [_] nil)
               :handle-available? (fn [_handle _user-id] true)}
              overrides)]
    {:deps deps
     :calls calls
     :call (partial update-user/update-user-use-case deps)}))

(defn- call-kinds
  [calls]
  (mapv first calls))

(deftest a-full-profile-save-trims-the-fields-and-keeps-the-handle-case
  (let [{:keys [call calls]}
        (harness {:find-user-by-id (fn [_] {:id user-id :location-id nil})
                  :resolve-location (fn [_] {:name "Tartu" :latitude 58.3776
                                            :longitude 26.729 :country-code "EE"
                                            :city-id 42})})
        [status result errors]
        (call {:user-id user-id
               :user {:name "  Ada Lovelace  "
                      :handle "  SpotlessSource  "
                      :avatar "public/avatar.png"
                      :description "  Sound money reader.  "}
               :location location-params})]
    (is (= :ok status))
    (is (= user-id (:id result)))
    (is (nil? errors))
    (is (= [:add-location :update] (remove #{:find} (call-kinds @calls))))
    (testing "the Handle keeps the owner's capitalisation"
      (is (= "SpotlessSource"
             (-> (first (filter #(= :update (first %)) @calls))
                 second second :handle))))))

(deftest a-valid-location-is-created-only-once
  (let [resolved {:name "Tartu" :latitude 58.3776 :longitude 26.729 :country-code "EE" :city-id 42}
        {:keys [call calls]}
        (harness {:resolve-location (fn [params]
                                      (is (= location-params params))
                                      resolved)})
        [status]
        (call {:user-id user-id
               :user {:name "Ada" :handle "SpotlessSource"}
               :location location-params})]
    (is (= :ok status))
    (is (= [:add-location :update] (remove #{:find} (call-kinds @calls))))
    (is (= resolved (second (first (filter #(= :add-location (first %)) @calls)))))
    (is (= 11 (-> (first (filter #(= :update (first %)) @calls))
                  second second :location-id)))))

(deftest an-existing-location-is-updated-rather-than-recreated
  (let [resolved {:name "Tallinn" :latitude 59.4 :longitude 24.7 :country-code "EE" :city-id 7}
        {:keys [call calls]}
        (harness {:find-user-by-id (fn [_] {:id user-id :location-id 7})
                  :resolve-location (fn [_] resolved)})
        [status]
        (call {:user-id user-id
               :user {:name "Ada" :handle "SpotlessSource"}
               :location location-params})]
    (is (= :ok status))
    (is (= [:update-location :update] (call-kinds @calls)))
    (is (= [7 resolved]
           (second (first (filter #(= :update-location (first %)) @calls)))))
    (is (not-any? #(= :add-location (first %)) @calls))
    (is (= 7 (-> (first (filter #(= :update (first %)) @calls))
                 second second :location-id)))))

(deftest clearing-a-location-sets-the-user-location-to-nil-without-touching-locations
  (let [{:keys [call calls]}
        (harness {:find-user-by-id (fn [_] {:id user-id :location-id 7})
                  :resolve-location (fn [_] nil)})
        [status]
        (call {:user-id user-id
               :user {:name "Ada" :handle "SpotlessSource"}
               :location {}})]
    (is (= :ok status))
    (is (= [:update] (call-kinds @calls)))
    (is (contains? (-> (first (filter #(= :update (first %)) @calls))
                       second second)
                   :location-id))
    (is (nil? (-> (first (filter #(= :update (first %)) @calls))
                  second second :location-id)))))

(deftest an-invalid-name-is-refused-before-any-write
  (doseq [name ["" "ab" (apply str (repeat 43 "a"))]]
    (testing (pr-str name)
      (let [{:keys [call calls]}
            (harness {:resolve-location (fn [_] location-params)})
            [status result errors]
            (call {:user-id user-id
                   :user {:name name :handle "SpotlessSource"}
                   :location location-params})]
        (is (= :error status))
        (is (nil? result))
        (is (= (profile/name-error name) (first (:name errors))))
        (is (not-any? #{:add-location :update-location :update} (call-kinds @calls)))))))

(deftest an-invalid-handle-is-refused-before-any-write
  (doseq [handle ["" "ab" "1Ada" "Ada-2" "Abcdefghijklmnopq"]]
    (testing (pr-str handle)
      (let [{:keys [call calls]}
            (harness {:resolve-location (fn [_] location-params)})
            [status result errors]
            (call {:user-id user-id
                   :user {:name "Ada" :handle handle}
                   :location location-params})]
        (is (= :error status))
        (is (nil? result))
        (is (= (profile/handle-error handle) (first (:handle errors))))
        (is (not-any? #{:add-location :update-location :update} (call-kinds @calls)))))))

(deftest a-handle-held-by-another-user-is-refused
  (let [{:keys [call calls]}
        (harness {:handle-available? (fn [_handle exclude-user-id]
                                       (is (= user-id exclude-user-id))
                                       false)})
        [status result errors]
        (call {:user-id user-id
               :user {:name "Ada" :handle "SpotlessSource"}
               :location {}})]
    (is (= :error status))
    (is (nil? result))
    (is (= profile/handle-taken-error (first (:handle errors))))
    (is (empty? (filter #{:update :add-location :update-location} (call-kinds @calls))))))

(deftest a-unique-index-conflict-becomes-a-handle-error
  (let [{:keys [call]}
        (harness {:update-user (fn [_ _]
                                 (throw (java.sql.SQLException.
                                         "duplicate key value violates unique constraint \"users_handle_lower_key\"")))}) 
        [status result errors]
        (call {:user-id user-id
               :user {:name "Ada" :handle "SpotlessSource"}
               :location {}})]
    (is (= :error status))
    (is (nil? result))
    (is (= profile/handle-taken-error (first (:handle errors))))))

(deftest an-unrelated-update-failure-is-a-form-error
  (let [{:keys [call]}
        (harness {:update-user (fn [_ _] nil)})
        [status result errors]
        (call {:user-id user-id
               :user {:name "Ada" :handle "SpotlessSource"}
               :location {}})]
    (is (= :error status))
    (is (nil? result))
    (is (seq (:user errors)))))

(deftest an-avatar-is-only-changed-when-it-was-submitted
  (testing "no avatar key keeps the saved avatar"
    (let [{:keys [call calls]}
          (harness {})]
      (call {:user-id user-id
             :user {:name "Ada" :handle "SpotlessSource"}
             :location {}})
      (is (not (contains? (-> (first (filter #(= :update (first %)) @calls))
                              second second)
                          :avatar)))))
  (testing "an explicit nil clears the avatar"
    (let [{:keys [call calls]}
          (harness {})]
      (call {:user-id user-id
             :user {:name "Ada" :handle "SpotlessSource" :avatar nil}
             :location {}})
      (is (contains? (-> (first (filter #(= :update (first %)) @calls))
                         second second)
                     :avatar))
      (is (nil? (-> (first (filter #(= :update (first %)) @calls))
                    second second :avatar))))))

(deftest an-unknown-user-is-refused-without-writing
  (let [{:keys [call calls]}
        (harness {:find-user-by-id (fn [_] nil)})
        [status result errors]
        (call {:user-id user-id
               :user {:name "Ada" :handle "SpotlessSource"}
               :location {}})]
    (is (= :error status))
    (is (nil? result))
    (is (seq errors))
    (is (empty? (filter #{:update :add-location :update-location} (call-kinds @calls))))))
