(ns galt.users.adapters.view-models-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.users.adapters.view-models :as view-models]))

(def alice #uuid "01900000-0000-7000-8000-000000000101")
(def bob #uuid "01900000-0000-7000-8000-000000000102")
(def carol #uuid "01900000-0000-7000-8000-000000000103")
(def group-id #uuid "01900000-0000-7000-8000-000000000201")

(defn- link-for-route
  [route params]
  (case route
    :groups/by-id (str "/groups/" (:id params))
    :users/by-id (str "/users/" (:id params))
    "/fallback"))

(defn- group-result
  [overrides]
  (merge {:groups [{:id group-id
                    :name "Austin Bitcoin"
                    :avatar nil
                    :role :founder
                    :members 148
                    :mutual? true}]
          :total 8
          :offset 0
          :limit 6
          :next-offset 1
          :query nil
          :common-only? false
          :exhausted? false}
         overrides))

(defn- groups-model
  [overrides]
  (view-models/groups-tab-view-model
   (merge {:owner-id alice
           :viewer-id carol
           :result (group-result nil)
           :asset-url (fn [key] (str "/files/" key))
           :link-for-route link-for-route
           :directory-url "/users/01900000-0000-7000-8000-000000000101/connections"}
          overrides)))

(deftest a-group-card-shows-members-role-and-link
  (let [group (first (:groups (groups-model nil)))]
    (is (= "/groups/01900000-0000-7000-8000-000000000201" (:href group)))
    (is (= "Austin Bitcoin" (:name group)))
    (is (= "148 members" (:member-label group)))
    (is (= "Founder" (:role-label group)))
    (is (some #{"bg-primary-container"} (:role-classes group)))
    (is (= "/assets/images/avatar-128x128.png" (:avatar-url group)))
    (is (true? (:mutual? group)))))

(deftest a-group-card-uses-the-singular-member-count
  (let [group (first (:groups (groups-model
                               {:result (group-result
                                         {:groups [{:id group-id
                                                    :name "Only One"
                                                    :role :member
                                                    :members 1}]})})))]
    (is (= "1 member" (:member-label group)))
    (is (= "Member" (:role-label group)))
    (is (some #{"bg-surface-container-lowest"} (:role-classes group)))))

(deftest a-groups-tab-carries-its-count-summary-and-paging
  (let [model (groups-model nil)]
    (is (= "Groups (8)" (:tab-label model)))
    (is (= 8 (:total model)))
    (is (= 1 (:shown model)))
    (is (= 1 (:next-offset model)))
    (is (= "Showing 1 of 8 — scroll for more" (:summary model)))
    (is (false? (:empty? model)))
    (is (true? (:show-common? model)))
    (is (= "/users/01900000-0000-7000-8000-000000000101/connections"
           (:groups-url model)))))

(deftest a-groups-tab-reports-the-last-page-and-empty-state
  (let [last-page (groups-model {:result (group-result
                                          {:total 7
                                           :offset 6
                                           :next-offset 7
                                           :exhausted? true})})]
    (is (= "Showing all 7" (:summary last-page))))
  (let [empty (groups-model {:result (group-result
                                      {:groups []
                                       :total 0
                                       :offset 0
                                       :next-offset 0
                                       :exhausted? true})})]
    (is (true? (:empty? empty)))
    (is (= "Groups (0)" (:tab-label empty)))
    (is (= "0 connections" (:summary empty)))))

(deftest common-visibility-follows-the-viewer
  (testing "the owner viewing their own Profile sees no common controls"
    (let [model (groups-model {:owner-id alice
                               :viewer-id alice})]
      (is (false? (:show-common? model)))
      (is (false? (get-in model [:groups 0 :mutual?]))
          "a mutual flag from the data is not shown on one's own Profile")))
  (testing "an anonymous visitor sees no common controls"
    (let [model (groups-model {:viewer-id nil})]
      (is (false? (:show-common? model)))
      (is (false? (get-in model [:groups 0 :mutual?]))))))
