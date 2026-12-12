(ns galt.users.adapters.profile-view-test
  (:require
   [charred.api :as charred]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.auth.support :as support]
   [galt.connections.domain.use-cases.show-connection :as show-connection]
   [galt.core.adapters.sse-helpers :as sse]
   [galt.users.adapters.handlers :as users]
   [galt.users.domain.use-cases.show-profile :as show-profile]
   [galt.users.domain.user-repository :as ur]
   [hiccup2.core :as h]
   [java-time.api :as jt]
   [ring.mock.request :as mock]))

(def alice #uuid "01900000-0000-7000-8000-000000000101")
(def bob #uuid "01900000-0000-7000-8000-000000000102")
(def group-id #uuid "01900000-0000-7000-8000-000000000201")

(defn- link-for-route
  [route & [params]]
  (case route
    :users/me "/users/me"
    :users.me/edit "/users/me/edit"
    :users/by-id (str "/users/" (:id params))
    :users.connections/directory (str "/users/" (:id params) "/connections")
    :groups/new "/groups/new"
    :groups/by-id (str "/groups/" (:id params))
    "/fallback"))

(defn- empty-people
  []
  {:people []
   :total 0
   :offset 0
   :limit 6
   :next-offset 0
   :query nil
   :common-only? false
   :exhausted? true})

(defn- empty-groups
  []
  {:groups []
   :total 0
   :offset 0
   :limit 6
   :next-offset 0
   :query nil
   :common-only? false
   :exhausted? true})

(defn- empty-requests
  []
  {:requests []
   :total 0
   :offset 0
   :limit 3
   :next-offset 0
   :exhausted? true})

(defn- deps
  [stores overrides]
  (let [users-repo (:users stores)
        profile-result {:user {:id alice
                               :name "Ada Lovelace"
                               :handle "AdaLovelace"
                               :avatar nil
                               :admin false
                               :description nil}
                        :location nil}]
    (merge {:user-repo users-repo
            :asset-url (fn [key] (str "/files/" key))
            :asset-key identity
            :render identity
            :layout identity
            :link-for-route link-for-route
            :find-user-by-id (partial ur/find-user-by-id users-repo)
            :show-profile-use-case (fn [_] [:ok profile-result])
            :show-connection-use-case (partial show-connection/show-connection-use-case
                                               {:find-connection (fn [_ _] nil)})
            :list-people-use-case (fn [_] [:ok (empty-people) nil])
            :list-user-groups-use-case (fn [_] [:ok (empty-groups) nil])
            :incoming-requests-use-case (fn [_] [:ok (empty-requests) nil])}
           overrides)))

(defn- html
  [response]
  (str (h/html (get-in response [:body :content]))))

(defn- capture-sse
  [_req send-cb]
  (let [sent (atom [])]
    (send-cb (fn [& args] (swap! sent conj (vec args))))
    {:status 200 :body @sent}))

(defn- patch-html
  [response selector]
  (->> (:body response)
       (keep (fn [[type data opts]]
               (when (and (= :html type) (= selector (:selector opts)))
                 (str (h/html data)))))
       first))

(defn- sent-signals
  [response]
  (apply merge (keep (fn [[type data _]] (when (= :signals type) data)) (:body response))))

(defn- datastar-request
  [uri signals]
  (-> (mock/request :get uri)
      (mock/header "datastar-request" "true")
      (assoc :path-params {:id (str alice)}
             :session {:user-id bob}
             :query-params {"datastar" (charred/write-json-str signals)})))

(defn- dir-request
  [signals patch-mode]
  (-> (mock/request :get (str "/users/" alice "/connections"))
      (mock/header "datastar-request" "true")
      (assoc :path-params {:id (str alice)}
             :session {:user-id bob}
             :query-params {"datastar" (charred/write-json-str signals)
                            "patch-mode" patch-mode})))

(deftest the-own-profile-shows-the-identity-banner-and-owner-actions
  (let [stores (support/stores)
        user-id (support/seed-user stores false)
        deps (deps stores
                   {:show-profile-use-case
                    (fn [_] [:ok {:user {:id user-id
                                         :name "Ada Lovelace"
                                         :handle "AdaLovelace"
                                         :admin true
                                         :description "**Sound** money"}
                                  :location {:name "London" :country-code "GB"}}])})
        response (users/show-my-profile deps {:session {:user-id user-id}})
        body (html response)]
    (is (= 200 (:status response)))
    (testing "the banner"
      (is (str/includes? body "Ada Lovelace"))
      (is (str/includes? body "@AdaLovelace"))
      (is (str/includes? body ">Admin<"))
      (is (str/includes? body "London • GB"))
      (is (str/includes? body "location_on"))
      (is (str/includes? body "/assets/images/default-user-avatar.png")))
    (testing "owner actions"
      (is (str/includes? body "Edit Profile"))
      (is (str/includes? body "href=\"/users/me/edit\""))
      (is (str/includes? body "Create Group"))
      (is (not (str/includes? body "Common connections"))))
    (testing "both tabs are mounted"
      (is (str/includes? body "People ("))
      (is (str/includes? body "Groups ("))
      (is (str/includes? body "Filter by name or @handle...")))
    (testing "the About Markdown is rendered"
      (is (str/includes? body ">About<"))
      (is (str/includes? body "<strong>Sound</strong>")))))

(deftest the-own-profile-via-the-id-route-still-offers-edit
  (let [stores (support/stores)
        user-id (support/seed-user stores false)
        deps (deps stores
                   {:show-profile-use-case
                    (fn [_] [:ok {:user {:id user-id :name "Ada" :handle "Ada"}
                                  :location nil}])})
        response (users/show-profile deps
                                     {:path-params {:id (str user-id)}
                                      :session {:user-id user-id}})]
    (is (= 200 (:status response)))
    (is (str/includes? (html response) "Edit Profile"))))

(deftest another-profile-hides-owner-actions-and-shows-the-common-switch
  (let [stores (support/stores)
        viewer-id (support/seed-user stores false)
        owner-id (support/seed-user stores false)
        requests (atom [])
        deps (deps stores
                   {:show-profile-use-case
                    (fn [_] [:ok {:user {:id owner-id
                                         :name "Bob Brown"
                                         :handle "bob"
                                         :description "Hello"}
                                  :location nil}])
                    :list-people-use-case
                    (fn [params]
                      (swap! requests conj params)
                      [:ok (empty-people) nil])})
        response (users/show-profile deps
                                     {:path-params {:id (str owner-id)}
                                      :session {:user-id viewer-id}})
        body (html response)]
    (is (= 200 (:status response)))
    (is (not (str/includes? body "Edit Profile")))
    (is (not (str/includes? body "Create Group")))
    (is (str/includes? body "Common connections"))
    (is (str/includes? body "role=\"switch\""))
    (is (str/includes? body "Connect"))
    (is (= viewer-id (:viewer-id (first @requests))))))

(deftest anonymous-visitors-see-a-public-profile-without-actions
  (let [stores (support/stores)
        owner-id (support/seed-user stores false)
        deps (deps stores
                   {:show-profile-use-case
                    (fn [_] [:ok {:user {:id owner-id
                                         :name "Bob Brown"
                                         :handle "bob"}
                                  :location nil}])
                    :show-connection-use-case
                    (fn [_] [:ok {:connection nil :state :anonymous} nil])})
        response (users/show-profile deps {:path-params {:id (str owner-id)}})
        body (html response)]
    (is (= 200 (:status response)))
    (is (not (str/includes? body "Edit Profile")))
    (is (not (str/includes? body "Common connections")))
    (is (not (str/includes? body "Create Group")))
    (is (not (str/includes? body "profile-connection-action")))))

(deftest blank-about-is-omitted-and-no-handle-or-location-is-fine
  (let [stores (support/stores)
        owner-id (support/seed-user stores false)
        deps (deps stores
                   {:show-profile-use-case
                    (fn [_] [:ok {:user {:id owner-id
                                         :name "Bob Brown"
                                         :handle nil
                                         :description "   "}
                                  :location nil}])})
        response (users/show-profile deps {:path-params {:id (str owner-id)}})
        body (html response)]
    (is (= 200 (:status response)))
    (is (not (str/includes? body ">About<")))
    (is (not (str/includes? body ">@")))))

(deftest malformed-profile-ids-are-400-and-missing-profiles-are-404
  (let [stores (support/stores)
        base-deps (deps stores nil)
        bad (users/show-profile base-deps {:path-params {:id "nope"}})
        missing-deps (deps stores
                           {:show-profile-use-case
                            (fn [_] [:error "Profile not found"])})
        missing (users/show-profile missing-deps
                                    {:path-params {:id (str #uuid "01900000-0000-7000-8000-000000000999")}})]
    (is (= 400 (:status bad)))
    (is (str/includes? (html bad) "Invalid profile address"))
    (is (str/includes? (html bad) "rounded-xl"))
    (is (= 404 (:status missing)))
    (is (str/includes? (html missing) "Profile not found"))))

(deftest the-groups-tab-renders-counts-roles-and-mutual-markers
  (let [stores (support/stores)
        viewer-id (support/seed-user stores false)
        owner-id (support/seed-user stores false)
        group-result {:groups [{:id group-id
                                :name "Austin Bitcoin"
                                :avatar nil
                                :role :founder
                                :members 148
                                :mutual? true}]
                      :total 1
                      :offset 0
                      :limit 6
                      :next-offset 1
                      :query nil
                      :common-only? false
                      :exhausted? true}
        deps (deps stores
                   {:show-profile-use-case
                    (fn [_] [:ok {:user {:id owner-id :name "Bob" :handle "bob"}
                                  :location nil}])
                    :list-user-groups-use-case (fn [_] [:ok group-result nil])})
        response (users/show-profile deps
                                     {:path-params {:id (str owner-id)}
                                      :session {:user-id viewer-id}
                                      :query-params {"tab" "groups"}})
        body (html response)]
    (is (= 200 (:status response)))
    (is (str/includes? body "connections-groups-count\">1<"))
    (is (str/includes? body "Austin Bitcoin"))
    (is (str/includes? body "148 members • Mutual"))
    (is (str/includes? body ">Founder<"))
    (is (str/includes? body (str "href=\"/groups/" group-id "\"")))
    (is (str/includes? body "aria-selected=\"true\""))
    (is (not (str/includes? body "connections-people-results")))))

(deftest user-text-is-escaped-in-the-profile
  (let [stores (support/stores)
        owner-id (support/seed-user stores false)
        deps (deps stores
                   {:show-profile-use-case
                    (fn [_] [:ok {:user {:id owner-id
                                         :name "<script>alert(1)</script>"
                                         :handle "<b>handle</b>"}
                                  :location nil}])
                    :list-user-groups-use-case
                    (fn [_] [:ok (assoc (empty-groups)
                                        :groups [{:id group-id
                                                  :name "<i>Group</i>"
                                                  :role :member
                                                  :members 1}]
                                        :total 1)
                             nil])})
        body (html (users/show-profile deps
                                       {:path-params {:id (str owner-id)}
                                        :query-params {"tab" "groups"}}))]
    (is (not (str/includes? body "<script>alert(1)</script>")))
    (is (str/includes? body "&lt;script&gt;alert(1)&lt;/script&gt;"))
    (is (str/includes? body "&lt;b&gt;handle&lt;/b&gt;"))
    (is (str/includes? body "&lt;i&gt;Group&lt;/i&gt;"))))

(deftest the-directory-endpoint-searches-groups-by-name-and-role
  (let [stores (support/stores)
        owner-id alice
        seen (atom [])
        deps (deps stores
                   {:find-user-by-id (constantly {:id owner-id})
                    :list-user-groups-use-case
                    (fn [params]
                      (swap! seen conj params)
                      [:ok (assoc (empty-groups)
                                  :groups [{:id group-id
                                            :name "Founder Salon"
                                            :role :founder
                                            :members 12
                                            :mutual? true}]
                                  :total 1
                                  :next-offset 1
                                  :query (:query params))
                       nil])})
        response (users/show-profile-connections
                  deps
                  {:path-params {:id (str owner-id)}
                   :session {:user-id bob}
                   :query-params {"query" "Founder" "tab" "groups"}})
        body (str (h/html (:body response)))]
    (is (= 200 (:status response)))
    (is (= "Founder" (:query (first @seen))))
    (is (str/includes? body "Founder Salon"))
    (is (str/includes? body "connections-groups-count\">1<"))
    (is (str/includes? body "12 members"))
    (is (str/includes? body ">Founder<"))))

(deftest datastar-group-search-patches-the-tablist-and-panel
  (let [stores (support/stores)
        deps (deps stores
                   {:find-user-by-id (constantly {:id alice})
                    :list-user-groups-use-case
                    (fn [_] [:ok (assoc (empty-groups)
                                        :groups [{:id group-id
                                                  :name "Austin Bitcoin"
                                                  :role :admin
                                                  :members 86}]
                                        :total 1
                                        :next-offset 1)
                             nil])})
        response (with-redefs [sse/with-sse capture-sse]
                   (users/show-profile-connections
                    deps
                    (datastar-request (str "/users/" alice "/connections")
                                      {"connectionsTab" "groups"
                                       "connectionsQuery" "Austin"})))]
    (is (= 200 (:status response)))
    (is (str/includes? (patch-html response "#connections-tablist")
                       "connections-groups-count\">1<"))
    (is (str/includes? (patch-html response "#connections-panel") "Austin Bitcoin"))
    (is (str/includes? (patch-html response "#connections-panel") "86 members"))
    (is (= "groups" (:connectionsTab (sent-signals response))))))

(deftest group-pagination-appends-in-place
  (let [stores (support/stores)
        seen (atom [])
        deps (deps stores
                   {:find-user-by-id (constantly {:id alice})
                    :list-user-groups-use-case
                    (fn [params]
                      (swap! seen conj params)
                      [:ok (assoc (empty-groups)
                                  :groups [{:id group-id
                                            :name "Second Page"
                                            :role :member
                                            :members 3}]
                                  :total 7
                                  :offset (:offset params)
                                  :next-offset 7
                                  :exhausted? true)
                       nil])})
        response (with-redefs [sse/with-sse capture-sse]
                   (users/show-profile-connections
                    deps
                    (dir-request {"connectionsTab" "groups"
                                  "connectionsGroupsOffset" 6}
                                 "append")))]
    (is (= 6 (:offset (first @seen))))
    (is (str/includes? (patch-html response "#connections-groups-grid") "Second Page"))
    (is (= "Showing all 7" (patch-html response "#connections-groups-summary")))
    (is (= 7 (:connectionsGroupsOffset (sent-signals response))))
    (is (true? (:connectionsGroupsExhausted (sent-signals response))))))

(deftest people-pagination-appends-through-the-directory
  (let [stores (support/stores)
        seen (atom [])
        deps (deps stores
                   {:find-user-by-id (constantly {:id alice})
                    :list-people-use-case
                    (fn [params]
                      (swap! seen conj params)
                      [:ok (assoc (empty-people)
                                  :people [{:id bob
                                            :name "Second Page Person"
                                            :handle "second"
                                            :avatar nil}]
                                  :total 7
                                  :offset (:offset params)
                                  :next-offset 7
                                  :exhausted? true)
                       nil])})
        response (with-redefs [sse/with-sse capture-sse]
                   (users/show-profile-connections
                    deps
                    (dir-request {"connectionsTab" "people"
                                  "connectionsOffset" 6}
                                 "append")))]
    (is (= 6 (:offset (first @seen))))
    (is (str/includes? (patch-html response "#connections-people-grid")
                       "Second Page Person"))
    (is (= "Showing all 7" (patch-html response "#connections-people-summary")))
    (is (= 7 (:connectionsOffset (sent-signals response))))
    (is (true? (:connectionsExhausted (sent-signals response))))))

(deftest a-search-refreshes-both-tab-counts
  (let [stores (support/stores)
        people-seen (atom [])
        groups-seen (atom [])
        deps (deps stores
                   {:find-user-by-id (constantly {:id alice})
                    :list-people-use-case
                    (fn [params]
                      (swap! people-seen conj params)
                      [:ok (assoc (empty-people)
                                  :people [{:id bob :name "Ada Fan" :handle "adafan"}]
                                  :total 2
                                  :next-offset 1
                                  :query (:query params))
                       nil])
                    :list-user-groups-use-case
                    (fn [params]
                      (swap! groups-seen conj params)
                      [:ok (assoc (empty-groups)
                                  :groups [{:id group-id
                                            :name "Ada Salon"
                                            :role :member
                                            :members 9}]
                                  :total 1
                                  :next-offset 1
                                  :query (:query params))
                       nil])})
        response (with-redefs [sse/with-sse capture-sse]
                   (users/show-profile-connections
                    deps
                    (datastar-request (str "/users/" alice "/connections")
                                      {"connectionsTab" "people"
                                       "connectionsQuery" "Ada"})))
        tablist (patch-html response "#connections-tablist")]
    (is (= "Ada" (:query (first @people-seen))))
    (is (= "Ada" (:query (first @groups-seen))))
    (is (str/includes? tablist "connections-people-count\">2<"))
    (is (str/includes? tablist "connections-groups-count\">1<"))
    (is (str/includes? (patch-html response "#connections-panel") "Ada Fan"))))

(deftest the-common-switch-refreshes-people-and-groups-together
  (let [stores (support/stores)
        people-params (atom [])
        group-params (atom [])
        deps (deps stores
                   {:find-user-by-id (constantly {:id alice})
                    :list-people-use-case
                    (fn [params]
                      (swap! people-params conj params)
                      [:ok (assoc (empty-people) :common-only? (:common-only? params)) nil])
                    :list-user-groups-use-case
                    (fn [params]
                      (swap! group-params conj params)
                      [:ok (assoc (empty-groups) :common-only? (:common-only? params)) nil])})
        response (with-redefs [sse/with-sse capture-sse]
                   (users/show-profile-connections
                    deps
                    (datastar-request (str "/users/" alice "/connections")
                                      {"connectionsCommonOnly" true})))]
    (is (true? (:common-only? (first @people-params))))
    (is (true? (:common-only? (first @group-params))))
    (is (str/includes? (patch-html response "#connections-tablist")
                       "connections-people-count\">0<"))
    (is (str/includes? (patch-html response "#connections-tablist")
                       "connections-groups-count\">0<"))
    (is (true? (:connectionsCommonOnly (sent-signals response))))))

(deftest the-directory-endpoint-rejects-bad-and-missing-profiles
  (let [stores (support/stores)
        deps (deps stores {:find-user-by-id (constantly nil)})]
    (is (= 400 (:status (users/show-profile-connections
                         deps {:path-params {:id "nope"}}))))
    (is (= 404 (:status (users/show-profile-connections
                         deps {:path-params {:id (str alice)}}))))))

(defn- pending-request-result
  [requester-id]
  {:requests [{:id requester-id
               :name "Bob Brown"
               :handle "bob"
               :avatar nil
               :requester-id requester-id
               :created-at (jt/local-date-time 2026 12 10 12 0)}]
   :total 4
   :offset 0
   :limit 3
   :next-offset 1
   :exhausted? true})

(deftest the-own-profile-shows-the-pending-requests-queue-between-about-and-connections
  (let [stores (support/stores)
        user-id (support/seed-user stores false)
        deps (deps stores
                   {:show-profile-use-case
                    (fn [_] [:ok {:user {:id user-id
                                         :name "Ada Lovelace"
                                         :handle "AdaLovelace"
                                         :description "Sound money"}
                                  :location nil}])
                    :incoming-requests-use-case
                    (fn [params]
                      (is (= user-id (:addressee-id params)))
                      [:ok (pending-request-result bob) nil])})
        body (html (users/show-my-profile deps {:session {:user-id user-id}}))
        about-index (str/index-of body ">About<")
        requests-index (str/index-of body ">Connection requests<")
        connections-index (str/index-of body ">Connections<")]
    (is (str/includes? body ">Connection requests<"))
    (is (re-find #"connection-requests-count[^>]*>4<" body))
    (is (str/includes? body "Accept all"))
    (is (str/includes? body "Deny all"))
    (is (str/includes? body "Bob Brown"))
    (is (str/includes? body "@bob"))
    (is (str/includes? body "• "))
    (is (str/includes? body "/assets/images/default-user-avatar.png"))
    (is (< about-index requests-index connections-index)
        "the queue mounts between About and Connections")))

(deftest the-own-profile-hides-the-queue-when-there-are-no-pending-requests
  (let [stores (support/stores)
        user-id (support/seed-user stores false)
        deps (deps stores
                   {:show-profile-use-case
                    (fn [_] [:ok {:user {:id user-id
                                         :name "Ada Lovelace"
                                         :handle "AdaLovelace"
                                         :description "Sound money"}
                                  :location nil}])})
        body (html (users/show-my-profile deps {:session {:user-id user-id}}))]
    (is (not (str/includes? body "Connection requests")))
    (is (not (str/includes? body "connection-requests-section")))))

(deftest other-profiles-and-anonymous-visitors-never-query-or-render-the-queue
  (let [stores (support/stores)
        viewer-id (support/seed-user stores false)
        owner-id (support/seed-user stores false)
        called (atom false)
        deps (deps stores
                   {:show-profile-use-case
                    (fn [_] [:ok {:user {:id owner-id
                                         :name "Bob Brown"
                                         :handle "bob"}
                                  :location nil}])
                    :incoming-requests-use-case
                    (fn [_]
                      (reset! called true)
                      [:ok (pending-request-result alice) nil])})]
    (testing "another signed-in User"
      (let [body (html (users/show-profile deps
                                           {:path-params {:id (str owner-id)}
                                            :session {:user-id viewer-id}}))]
        (is (not (str/includes? body "Connection requests")))
        (is (false? @called))))
    (testing "an anonymous visitor"
      (let [body (html (users/show-profile deps {:path-params {:id (str owner-id)}}))]
        (is (not (str/includes? body "Connection requests")))
        (is (false? @called))))))
