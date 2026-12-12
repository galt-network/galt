(ns galt.groups.domain.use-cases.add-group-test
  (:require
    [clojure.test :refer [deftest is testing]]
    [galt.groups.domain.entities.group :as group]
    [galt.groups.domain.use-cases.add-group :refer [add-group-use-case create-group]]))

(def ^:private founder-id #uuid "01a20000-0000-7000-8000-000000000002")

(defn- deps
  [& {:as overrides}]
  (merge {:gen-uuid (constantly #uuid "01a20000-0000-7000-8000-000000000003")
          :add-location (fn [location] (assoc location :id 7))
          :add-group (fn [founder group] (assoc group :founder-id founder))}
         overrides))

(defn- validation-deps
  [& {:as overrides}]
  (merge (deps)
         {:find-user-by-id (fn [_] {:id founder-id})
          :list-groups (fn [_] [])}
         overrides))

(defn- command
  [location]
  {:founder-id founder-id
   :name "Circle"
   :description "A circle"
   :location location})

(defn- group-command
  [& {:as overrides}]
  (merge {:founder-id founder-id
          :name "Circle"
          :description "A circle"
          :location {:name "Tallinn" :latitude 59.4 :longitude 24.7}}
         overrides))

(deftest creates-a-group-without-a-location
  (let [add-location (atom false)
        created (create-group (deps :add-location (fn [l] (reset! add-location true) l))
                              (command {:name "" :latitude nil :longitude nil}))]
    (is (false? @add-location))
    (is (nil? (:location-id created)))
    (is (= "Circle" (:name created)))))

(deftest creates-a-group-with-a-location
  (let [created (create-group (deps) (command {:name "Tallinn" :latitude 59.4 :longitude 24.7}))]
    (is (= 7 (:location-id created)))))

(deftest a-group-name-is-trimmed-before-saving
  (let [saved (atom nil)
        [status _] (add-group-use-case
                     (validation-deps :add-group (fn [_ g] (reset! saved g)))
                     (group-command :name "  Circle  "))]
    (is (= :ok status))
    (is (= "Circle" (:name @saved)))
    (is (= "A circle" (:description @saved)))))

(deftest a-group-name-must-be-three-to-sixty-four-characters
  (doseq [name ["ab" "  ab  " "" nil (apply str (repeat 65 "a"))]]
    (let [called? (atom false)
          [status result errors] (add-group-use-case
                                   (validation-deps
                                     :add-group (fn [_ _] (reset! called? true)))
                                   (group-command :name name))]
      (is (= :error status) (pr-str name))
      (is (nil? result))
      (is (some #{group/name-length-error} errors))
      (is (false? @called?)))))

(deftest a-group-description-is-optional-markdown
  (doseq [description [nil "" "   "]]
    (let [saved (atom nil)
          [status _] (add-group-use-case
                       (validation-deps :add-group (fn [_ g] (reset! saved g)))
                       (group-command :description description))]
      (is (= :ok status) (pr-str description))
      (is (= "" (:description @saved)))))
  (let [saved (atom nil)]
    (add-group-use-case (validation-deps :add-group (fn [_ g] (reset! saved g)))
                        (group-command :description "  A short note.  "))
    (is (= "A short note." (:description @saved)))))

(deftest a-group-name-is-globally-unique
  (let [called? (atom false)
        queried-name (atom nil)
        [status _ errors] (add-group-use-case
                            (validation-deps
                              :list-groups (fn [{:keys [name]}]
                                             (reset! queried-name name)
                                             (if name [{:id #uuid "01a20000-0000-7000-8000-000000000009"}] []))
                              :add-group (fn [_ _] (reset! called? true)))
                            (group-command :name "  Circle  "))]
    (is (= :error status))
    (is (some #{"There already is a group with that name"} errors))
    (is (= "Circle" @queried-name))
    (is (false? @called?))))

(deftest a-founder-may-have-at-most-one-hundred-groups
  (testing "the hundredth Group may be created"
    (let [[status _] (add-group-use-case
                       (validation-deps
                         :list-groups (fn [{:keys [name]}]
                                        (if name [] (vec (repeat 99 {:id (random-uuid)})))))
                       (group-command))]
      (is (= :ok status))))
  (testing "a hundred and first Group is rejected"
    (let [called? (atom false)
          [status _ errors] (add-group-use-case
                              (validation-deps
                                :list-groups (fn [{:keys [name]}]
                                               (if name [] (vec (repeat 100 {:id (random-uuid)}))))
                                :add-group (fn [_ _] (reset! called? true)))
                              (group-command))]
      (is (= :error status))
      (is (some #{"Maximum number of groups per user reached"} errors))
      (is (false? @called?)))))
