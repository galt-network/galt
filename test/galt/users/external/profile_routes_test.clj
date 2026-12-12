(ns galt.users.external.profile-routes-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.auth.support :as support]
   [galt.core.infrastructure.web.helpers :as web-helpers]
   [galt.core.infrastructure.web.routes :as core-routes]
   [galt.users.domain.user-repository :as ur]
   [galt.users.external.routes :as users-routes]
   [hiccup2.core :as h]
   [ring.middleware.session.memory :as memory]
   [ring.middleware.session.store :as session-store]
   [ring.mock.request :as mock]))

(def group-id #uuid "01900000-0000-7000-8000-000000000201")

(defn- empty-people []
  {:people []
   :total 0
   :offset 0
   :limit 6
   :next-offset 0
   :query nil
   :common-only? false
   :exhausted? true})

(defn- empty-groups []
  {:groups []
   :total 0
   :offset 0
   :limit 6
   :next-offset 0
   :query nil
   :common-only? false
   :exhausted? true})

(defn- empty-requests []
  {:requests []
   :total 0
   :offset 0
   :limit 3
   :next-offset 0
   :exhausted? true})

(defn- link-for-route
  [route & [params]]
  (case route
    :users/me "/users/me"
    :users.me/edit "/users/me/edit"
    :users/by-id (str "/users/" (:id params))
    :users.connections/directory (str "/users/" (:id params) "/connections")
    :users.connections/requests "/users/me/connection-requests"
    :users.connections/request-accept
    (str "/users/me/connection-requests/" (:requester-id params) "/accept")
    :users.connections/request-decline
    (str "/users/me/connection-requests/" (:requester-id params) "/decline")
    :users.connections/accept-all "/users/me/connection-requests/accept-all"
    :users.connections/deny-all "/users/me/connection-requests/deny-all"
    :groups/new "/groups/new"
    :groups/by-id (str "/groups/" (:id params))
    "/fallback"))

(defn- deps
  [stores overrides]
  (let [user-repo (:users stores)]
    (merge {:user-repo user-repo
            :asset-url identity
            :asset-key identity
            :render web-helpers/render-html
            :with-layout web-helpers/with-layout
            :with-new-layout web-helpers/with-new-layout
            :link-for-route link-for-route
            :find-user-by-id (partial ur/find-user-by-id user-repo)
            :show-profile-use-case
            (fn [{:keys [user-id]}]
              (if-let [user (ur/find-user-by-id user-repo user-id)]
                [:ok {:user user :location nil}]
                [:error "Profile not found"]))
            :show-connection-use-case
            (fn [_] [:ok {:connection nil :state :none} nil])
            :list-people-use-case (fn [_] [:ok (empty-people) nil])
            :list-user-groups-use-case (fn [_] [:ok (empty-groups) nil])
            :incoming-requests-use-case (fn [_] [:ok (empty-requests) nil])}
           overrides)))

(defn- handler
  [deps session-user-id]
  (let [store (memory/memory-store)]
    (when session-user-id
      (session-store/write-session store "test-session" {:user-id session-user-id}))
    (core-routes/handler store
                         (users-routes/router deps)
                         {:find-user-by-id (partial ur/find-user-by-id (:user-repo deps))})))

(defn- call
  [deps session-user-id request]
  ((handler deps session-user-id)
   (cond-> request
     session-user-id (assoc-in [:cookies "ring-session"] {:value "test-session"}))))

(defn- seeded-user
  [stores name handle admin?]
  (let [user-id (support/seed-user stores admin?)
        user-repo (:users stores)]
    (ur/update-user user-repo user-id {:name name :handle handle})
    user-id))

(defn- tailwind-page?
  [body]
  (and (str/includes? body "/assets/css/tailwind.css")
       (not (str/includes? body "bulma.min.css"))))

(deftest a-public-profile-renders-in-the-tailwind-layout
  (let [stores (support/stores)
        owner-id (seeded-user stores "Ada Lovelace" "AdaLovelace" false)
        deps (deps stores nil)
        response (call deps nil (mock/request :get (str "/users/" owner-id)))
        body (:body response)]
    (is (= 200 (:status response)))
    (is (tailwind-page? body))
    (is (str/includes? body "Ada Lovelace"))
    (is (str/includes? body "@AdaLovelace"))
    (is (str/includes? body "Connections"))
    (is (not (str/includes? body "Edit Profile")))
    (is (not (str/includes? body "Create Group")))
    (is (not (str/includes? body "Common connections")))))

(deftest the-own-profile-shows-edit-and-create-group-in-the-tailwind-layout
  (let [stores (support/stores)
        user-id (seeded-user stores "Ada Lovelace" "AdaLovelace" true)
        deps (deps stores nil)
        response (call deps user-id (mock/request :get "/users/me"))
        body (:body response)]
    (is (= 200 (:status response)))
    (is (tailwind-page? body))
    (is (str/includes? body ">Admin<"))
    (is (str/includes? body "Edit Profile"))
    (is (str/includes? body "href=\"/users/me/edit\""))
    (is (str/includes? body "Create Group"))
    (is (not (str/includes? body "Common connections")))))

(deftest viewing-one-s-own-id-also-offers-edit
  (let [stores (support/stores)
        user-id (seeded-user stores "Ada Lovelace" "AdaLovelace" false)
        deps (deps stores nil)
        response (call deps user-id (mock/request :get (str "/users/" user-id)))]
    (is (= 200 (:status response)))
    (is (str/includes? (:body response) "Edit Profile"))
    (is (str/includes? (:body response) "Create Group"))))

(deftest another-profile-shows-the-common-switch-without-owner-actions
  (let [stores (support/stores)
        viewer-id (seeded-user stores "Ada Lovelace" "AdaLovelace" false)
        owner-id (seeded-user stores "Bob Brown" "bob" false)
        deps (deps stores nil)
        response (call deps viewer-id (mock/request :get (str "/users/" owner-id)))
        body (:body response)]
    (is (= 200 (:status response)))
    (is (not (str/includes? body "Edit Profile")))
    (is (not (str/includes? body "Create Group")))
    (is (str/includes? body "Common connections"))
    (is (str/includes? body "role=\"switch\""))))

(deftest users-me-requires-a-signed-in-user
  (let [stores (support/stores)
        deps (deps stores nil)
        response (call deps nil (mock/request :get "/users/me"))]
    (is (= 302 (:status response)))
    (is (str/includes? (get-in response [:headers "Location"]) "/login"))))

(deftest malformed-and-missing-profiles-render-tailwind-errors
  (let [stores (support/stores)
        deps (deps stores nil)
        bad (call deps nil (mock/request :get "/users/not-a-uuid"))
        missing (call deps nil
                       (mock/request :get (str "/users/"
                                               #uuid "01900000-0000-7000-8000-000000000999")))]
    (is (= 400 (:status bad)))
    (is (tailwind-page? (:body bad)))
    (is (str/includes? (:body bad) "Invalid profile address"))
    (is (= 404 (:status missing)))
    (is (tailwind-page? (:body missing)))
    (is (str/includes? (:body missing) "Profile not found"))))

(deftest the-me-directory-uses-the-session-user
  (let [stores (support/stores)
        user-id (seeded-user stores "Ada Lovelace" "AdaLovelace" false)
        deps (deps stores nil)]
    (testing "signed-in Users get their own directory"
      (let [response (call deps user-id (mock/request :get "/users/me/connections"))]
        (is (= 200 (:status response)))
        (is (str/includes? (str (h/html (:body response)))
                           "connections-groups-tab"))))
    (testing "anonymous visitors are sent to login"
      (let [response (call deps nil (mock/request :get "/users/me/connections"))]
        (is (= 302 (:status response)))
        (is (str/includes? (get-in response [:headers "Location"]) "/login"))))))

(deftest the-groups-directory-endpoint-serves-search-and-tailwind-errors
  (let [stores (support/stores)
        owner-id (seeded-user stores "Ada Lovelace" "AdaLovelace" false)
        group-result {:groups [{:id group-id
                                :name "Founder Salon"
                                :role :founder
                                :members 12
                                :mutual? false}]
                      :total 1
                      :offset 0
                      :limit 6
                      :next-offset 1
                      :query "Founder"
                      :common-only? false
                      :exhausted? true}
        deps (deps stores
                   {:list-user-groups-use-case (fn [_] [:ok group-result nil])})
        response (call deps nil
                       (mock/request :get (str "/users/" owner-id "/connections")
                                     {"query" "Founder" "tab" "groups"}))
        body (str (h/html (:body response)))]
    (is (= 200 (:status response)))
    (is (str/includes? body "Founder Salon"))
    (is (str/includes? body "connections-groups-count\">1<"))
    (is (str/includes? body "12 members"))
    (is (= 400 (:status (call deps nil (mock/request :get "/users/nope/connections")))))
    (is (= 404 (:status
                (call deps nil
                      (mock/request :get (str "/users/"
                                              #uuid "01900000-0000-7000-8000-000000000999"
                                              "/connections"))))))))

(defn- pending-request-result
  [requester-id]
  {:requests [{:id requester-id
               :name "Bob Brown"
               :handle "bob"
               :avatar nil
               :requester-id requester-id
               :created-at (java.time.LocalDateTime/of 2026 12 10 12 0)}]
   :total 1
   :offset 0
   :limit 3
   :next-offset 1
   :exhausted? true})

(deftest the-request-queue-is-mounted-only-on-the-own-profile
  (let [stores (support/stores)
        viewer-id (seeded-user stores "Ada Lovelace" "AdaLovelace" false)
        owner-id (seeded-user stores "Bob Brown" "bob" false)
        deps-with-requests (deps stores
                                  {:incoming-requests-use-case
                                   (fn [_] [:ok (pending-request-result owner-id) nil])})
        own-body (:body (call deps-with-requests viewer-id
                                         (mock/request :get "/users/me")))
        own-by-id-body (:body (call deps-with-requests viewer-id
                                               (mock/request :get (str "/users/" viewer-id))))
        empty-body (:body (call (deps stores nil) viewer-id
                                (mock/request :get "/users/me")))
        other-body (:body (call deps-with-requests viewer-id
                                        (mock/request :get (str "/users/" owner-id))))
        anonymous-body (:body (call deps-with-requests nil
                                           (mock/request :get (str "/users/" owner-id))))]
    (is (str/includes? own-body ">Connection requests<"))
    (is (str/includes? own-by-id-body ">Connection requests<"))
    (is (re-find #"connection-requests-count[^>]*>1<" own-body))
    (is (str/includes? own-body "Bob Brown"))
    (is (str/includes? own-body "Accept all"))
    (is (str/includes? own-body "Deny all"))
    (is (not (str/includes? empty-body "Connection requests")))
    (is (not (str/includes? other-body "Connection requests")))
    (is (not (str/includes? anonymous-body "Connection requests")))))
