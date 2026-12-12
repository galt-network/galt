(ns galt.connections.adapters.view-models-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.connections.adapters.view-models :as view-models]))

(def alice #uuid "01900000-0000-7000-8000-000000000101")
(def bob #uuid "01900000-0000-7000-8000-000000000102")
(def carol #uuid "01900000-0000-7000-8000-000000000103")

(defn- link-for-route
  [route params]
  (case route
    :users.connections/connect (str "/users/" (:id params) "/connect")
    :users.connections/accept (str "/users/" (:id params) "/connection/accept")
    :users.connections/people (str "/users/" (:id params) "/connections/people")
    :users/by-id (str "/users/" (:id params))
    "/fallback"))

(deftest the-banner-model-covers-every-viewer-state
  (let [base {:viewer-id nil :profile-user-id bob :link-for-route link-for-route}]
    (is (= :anonymous (:state (view-models/banner-view-model base))))
    (is (= :self (:state (view-models/banner-view-model
                          (assoc base :viewer-id bob)))))
    (is (= :none (:state (view-models/banner-view-model
                          (assoc base :viewer-id alice)))))
    (is (= :pending-outgoing
           (:state (view-models/banner-view-model
                    (assoc base :viewer-id alice
                           :connection {:requester-id alice :addressee-id bob :status :pending})))))
    (is (= :pending-incoming
           (:state (view-models/banner-view-model
                    (assoc base :viewer-id alice
                           :connection {:requester-id bob :addressee-id alice :status :pending})))))
    (is (= :connected
           (:state (view-models/banner-view-model
                    (assoc base :viewer-id alice
                           :connection {:requester-id bob :addressee-id alice :status :accepted})))))
    (let [model (view-models/banner-view-model (assoc base :viewer-id alice))]
      (is (= "/users/01900000-0000-7000-8000-000000000102/connect"
             (:connect-url model)))
      (is (= "/users/01900000-0000-7000-8000-000000000102/connection/accept"
             (:accept-url model))))))

(deftest the-people-model-builds-cards-counts-and-summaries
  (let [result {:people [{:id bob :name "Bob Brown" :handle "bob" :avatar nil
                          :mutual? true}]
                :total 8
                :offset 0
                :limit 6
                :next-offset 6
                :query nil
                :common-only? false
                :exhausted? false}
        model (view-models/people-view-model
               {:owner-id alice :viewer-id carol
                :result result
                :asset-url (fn [key] (str "/files/" key))
                :link-for-route link-for-route})]
    (is (= 8 (:total model)))
    (is (= 1 (:shown model)))
    (is (= "People (8)" (:tab-label model)))
    (is (= "Showing 1 of 8 — scroll for more" (:summary model)))
    (is (false? (:exhausted? model)))
    (is (true? (:show-common? model)))
    (is (= "/users/01900000-0000-7000-8000-000000000102"
           (get-in model [:people 0 :href])))
    (is (= "/assets/images/default-user-avatar.png"
           (get-in model [:people 0 :avatar-url])))
    (is (= "@bob" (get-in model [:people 0 :handle-label])))))

(deftest the-people-model-handles-the-last-page-and-empty-state
  (let [result {:people [{:id bob :name "Bob" :handle "bob"}]
                :total 7 :offset 6 :limit 6 :next-offset 7
                :common-only? false :exhausted? true}
        model (view-models/people-view-model
               {:owner-id alice :viewer-id nil :result result
                :link-for-route link-for-route})]
    (is (= "Showing all 7" (:summary model)))
    (is (false? (:show-common? model))))
  (let [model (view-models/people-view-model
               {:owner-id alice :viewer-id nil
                :result {:people [] :total 0 :offset 0 :limit 6 :next-offset 0
                         :common-only? false :exhausted? true}
                :link-for-route link-for-route})]
    (is (= "0 connections" (:summary model)))
    (is (true? (:empty? model)))
    (is (= "People (0)" (:tab-label model)))))

(deftest common-connections-are-hidden-on-own-profiles-and-for-anonymous-visitors
  (let [result {:people [] :total 0 :offset 0 :limit 6 :next-offset 0
                :common-only? false :exhausted? true}]
    (is (false? (:show-common? (view-models/people-view-model
                                {:owner-id alice :viewer-id alice :result result}))))
    (is (false? (:show-common? (view-models/people-view-model
                                {:owner-id alice :viewer-id nil :result result}))))))
