(ns galt.connections.adapters.view-models-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.connections.adapters.view-models :as view-models]
   [java-time.api :as jt]))

(def alice #uuid "01900000-0000-7000-8000-000000000101")
(def bob #uuid "01900000-0000-7000-8000-000000000102")
(def carol #uuid "01900000-0000-7000-8000-000000000103")

(defn- link-for-route
  [route params]
  (case route
    :users.connections/connect (str "/users/" (:id params) "/connect")
    :users.connections/accept (str "/users/" (:id params) "/connection/accept")
    :users.connections/people (str "/users/" (:id params) "/connections/people")
    :users.connections/requests "/users/me/connection-requests"
    :users.connections/request-accept
    (str "/users/me/connection-requests/" (:requester-id params) "/accept")
    :users.connections/request-decline
    (str "/users/me/connection-requests/" (:requester-id params) "/decline")
    :users.connections/accept-all "/users/me/connection-requests/accept-all"
    :users.connections/deny-all "/users/me/connection-requests/deny-all"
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
    (is (= "Showing 1 of 8 — scroll for more" (:summary model)))
    (is (false? (:exhausted? model)))
    (is (true? (:show-common? model)))
    (is (true? (get-in model [:people 0 :mutual?])))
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
    (is (true? (:empty? model)))))

(deftest common-connections-are-hidden-on-own-profiles-and-for-anonymous-visitors
  (let [result {:people [{:id bob :name "Bob" :handle "bob" :mutual? true}]
                :total 1 :offset 0 :limit 6 :next-offset 1
                :common-only? false :exhausted? true}]
    (testing "the owner sees no mutual marker even when a repository returns one"
      (let [model (view-models/people-view-model
                   {:owner-id alice :viewer-id alice :result result})]
        (is (false? (:show-common? model)))
        (is (false? (get-in model [:people 0 :mutual?])))))
    (testing "an anonymous visitor sees no mutual marker"
      (let [model (view-models/people-view-model
                   {:owner-id alice :viewer-id nil :result result})]
        (is (false? (:show-common? model)))
        (is (false? (get-in model [:people 0 :mutual?])))))
    (testing "another signed-in viewer sees the mutual marker"
      (let [model (view-models/people-view-model
                   {:owner-id alice :viewer-id carol :result result})]
        (is (true? (:show-common? model)))
        (is (true? (get-in model [:people 0 :mutual?])))))))

(defn- requests-result
  [overrides]
  (merge {:requests [{:id carol
                      :name "Carol Clark"
                      :handle "carol"
                      :avatar nil
                      :requester-id carol
                      :note "Hello! Saw your talk at the summit."
                      :created-at (jt/local-date-time 2026 12 10 12 0)}]
          :total 5
          :offset 0
          :limit 3
          :next-offset 3
          :exhausted? false}
         overrides))

(deftest the-requests-model-builds-rows-badge-and-bulk-targets
  (let [model (view-models/connection-requests-view-model
               {:addressee-id bob
                :result (requests-result nil)
                :asset-url (fn [key] (str "/files/" key))
                :link-for-route link-for-route
                :now (jt/local-date-time 2026 12 12 12 0)})]
    (is (= 5 (:total model)))
    (is (= 3 (:next-offset model)))
    (is (false? (:exhausted? model)))
    (is (true? (:visible? model)))
    (is (false? (:empty? model)))
    (is (= "Showing 1 of 5 — scroll for more" (:summary model)))
    (is (= "/users/me/connection-requests" (:requests-url model)))
    (is (= "/users/me/connection-requests/accept-all" (:accept-all-url model)))
    (is (= "/users/me/connection-requests/deny-all" (:deny-all-url model)))
    (testing "the requester row"
      (is (= "Carol Clark" (get-in model [:requests 0 :name])))
      (is (= "@carol" (get-in model [:requests 0 :handle-label])))
      (is (= "/users/01900000-0000-7000-8000-000000000103"
             (get-in model [:requests 0 :href])))
      (is (= "/assets/images/default-user-avatar.png"
             (get-in model [:requests 0 :avatar-url])))
      (is (= "• 2d ago" (get-in model [:requests 0 :time-label])))
      (is (= "Hello! Saw your talk at the summit."
             (get-in model [:requests 0 :note])))
      (is (= (str "/users/me/connection-requests/" carol "/accept")
             (get-in model [:requests 0 :accept-url])))
      (is (= (str "/users/me/connection-requests/" carol "/decline")
             (get-in model [:requests 0 :decline-url]))))))

(deftest the-requests-model-hides-an-empty-queue-unless-forced
  (let [empty-result (requests-result {:requests [] :total 0 :offset 0
                                       :next-offset 0 :exhausted? true})
        hidden (view-models/connection-requests-view-model
                {:addressee-id bob :result empty-result
                 :link-for-route link-for-route})
        forced (view-models/connection-requests-view-model
                {:addressee-id bob :result empty-result
                 :link-for-route link-for-route :force-visible? true})]
    (is (false? (:visible? hidden)))
    (is (true? (:visible? forced)))
    (is (true? (:empty? forced)))
    (is (= "Showing all 0" (:summary forced)))))
