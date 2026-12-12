(ns galt.connections.external.routes-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.connections.adapters.memory-connection-repository :as memory]
   [galt.connections.domain.connection-repository :as repo]
   [galt.connections.domain.use-cases.accept :as accept]
   [galt.connections.domain.use-cases.bulk :as bulk]
   [galt.connections.domain.use-cases.connect :as connect]
   [galt.connections.domain.use-cases.deny :as deny]
   [galt.connections.domain.use-cases.people :as people]
   [galt.connections.domain.use-cases.requests :as requests]
   [galt.connections.domain.use-cases.show-connection :as show-connection]
   [galt.connections.external.routes :as routes]
   [galt.core.adapters.sse-helpers :as sse]
   [galt.core.infrastructure.web.routes :as core-routes]
   [hiccup2.core :as h]
   [reitit.core :as reitit]
   [ring.middleware.session.memory :as memory-session]
   [ring.middleware.session.store :as session-store]
   [ring.mock.request :as mock]))

(def alice #uuid "01900000-0000-7000-8000-000000000101")
(def bob #uuid "01900000-0000-7000-8000-000000000102")

(def carol #uuid "01900000-0000-7000-8000-000000000103")

(def users
  {alice {:id alice :name "Alice Adams" :handle "alice" :avatar nil}
   bob {:id bob :name "Bob Brown" :handle "bob" :avatar nil}
   carol {:id carol :name "Carol Clark" :handle "carol" :avatar nil}})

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
    :users/me "/users/me"
    "/fallback"))

(defn- repository []
  (memory/new-memory-connection-repository
   {:users-by-id users
    :clock (constantly #inst "2026-12-12T12:00:00")}))

(defn- deps [repository]
  {:request-connection-use-case
   (partial connect/connect-use-case
            {:request-connection (partial repo/request-connection repository)})
   :accept-connection-use-case
   (partial accept/accept-connection-use-case
            {:accept-connection (partial repo/accept-connection repository)})
   :deny-connection-use-case
   (partial deny/deny-connection-use-case
            {:deny-connection (partial repo/deny-connection repository)})
   :accept-all-connections-use-case
   (partial bulk/accept-all-use-case
            {:accept-all-incoming (partial repo/accept-all-incoming repository)})
   :deny-all-connections-use-case
   (partial bulk/deny-all-use-case
            {:deny-all-incoming (partial repo/deny-all-incoming repository)})
   :list-people-use-case
   (partial people/people-use-case
            {:list-people (partial repo/list-people repository)
             :count-people (partial repo/count-people repository)})
   :incoming-requests-use-case
   (partial requests/incoming-requests-use-case
            {:list-incoming-requests (partial repo/list-incoming-requests repository)
             :count-incoming-requests (partial repo/count-incoming-requests repository)})
   :show-connection-use-case
   (partial show-connection/show-connection-use-case
            {:find-connection (partial repo/find-connection repository)})
   :find-user-by-id (fn [id] (get users id))
   :asset-url identity
   :link-for-route link-for-route})

(defn- handler
  [repository session-user-id]
  (let [store (memory-session/memory-store)]
    (when session-user-id
      (session-store/write-session store "test-session" {:user-id session-user-id}))
    (core-routes/handler store
                         (routes/router (deps repository))
                         {:find-user-by-id (fn [id] (get users id))})))

(defn- call
  [repository session-user-id request]
  ((handler repository session-user-id)
   (cond-> request
     session-user-id (assoc-in [:cookies "ring-session"] {:value "test-session"}))))

(deftest the-people-endpoint-is-public
  (let [repository (repository)]
    (repo/request-connection repository bob alice)
    (repo/accept-connection repository bob alice)
    (let [response (call repository nil
                         (mock/request :get (str "/users/" alice "/connections/people")))]
      (is (= 200 (:status response)))
      (is (str/includes? (str (h/html (:body response))) "Bob Brown")))))

(deftest connect-requires-a-signed-in-user
  (let [repository (repository)
        response (call repository nil
                       (mock/request :post (str "/users/" bob "/connect")))]
    (is (= 302 (:status response)))
    (is (str/includes? (get-in response [:headers "Location"]) "/login"))
    (is (nil? (repo/find-connection repository alice bob)))))

(deftest connect-route-creates-a-pending-connection
  (let [repository (repository)
        note "Hello. I would like to connect with you"
        response (call repository alice
                       (-> (mock/request :post (str "/users/" bob "/connect"))
                           (mock/body {:note note})))]
    (is (= 303 (:status response)))
    (is (= :pending (:status (repo/find-connection repository alice bob))))
    (is (= note (:note (repo/find-connection repository alice bob))))))

(deftest datastar-connect-route-reads-the-note-signal-and-saves-it
  (let [repository (repository)
        note "Hello Bob, great meeting you!"
        capture (fn [_req send-cb]
                  (let [sent (atom [])]
                    (send-cb (fn [& args] (swap! sent conj (vec args))))
                    {:status 200 :body @sent}))
        response (with-redefs [sse/with-sse capture]
                   (call repository alice
                         (-> (mock/request :post (str "/users/" bob "/connect"))
                             (mock/header "datastar-request" "true")
                             (mock/json-body {:connectNote note}))))]
    (is (= 200 (:status response)))
    (is (= :pending (:status (repo/find-connection repository alice bob))))
    (is (= note (:note (repo/find-connection repository alice bob))))))

(deftest anonymous-datastar-connect-is-sent-to-login
  (let [repository (repository)
        capture (fn [_req send-cb]
                  (let [sent (atom [])]
                    (send-cb (fn [& args] (swap! sent conj (vec args))))
                    {:status 200 :body @sent}))
        response (with-redefs [sse/with-sse capture]
                   (call repository nil
                         (-> (mock/request :post (str "/users/" bob "/connect"))
                             (mock/header "datastar-request" "true"))))]
    (is (= :to-url (first (first (:body response)))))
    (is (str/includes? (second (first (:body response))) "/login"))))

(deftest the-me-people-endpoint-requires-a-signed-in-user
  (let [repository (repository)]
    (testing "anonymous visitors are sent to login"
      (let [response (call repository nil
                           (mock/request :get "/users/me/connections/people"))]
        (is (= 302 (:status response)))
        (is (str/includes? (get-in response [:headers "Location"]) "/login"))))
    (testing "the signed-in User sees their own People"
      (let [response (call repository alice
                           (mock/request :get "/users/me/connections/people"))]
        (is (= 200 (:status response)))))))

(deftest malformed-and-missing-people-profiles-fail-cleanly
  (let [repository (repository)]
    (is (= 400 (:status (call repository nil
                              (mock/request :get "/users/not-a-uuid/connections/people")))))
    (is (= 404 (:status (call repository nil
                              (mock/request :get (str "/users/"
                                                      #uuid "01900000-0000-7000-8000-000000000999"
                                                      "/connections/people"))))))))

(deftest the-disconnect-and-deny-profile-routes-are-not-mounted
  (let [router (routes/router (deps (repository)))]
    (is (nil? (reitit/match-by-path router (str "/users/" bob "/connection"))))
    (is (nil? (reitit/match-by-path router (str "/users/" bob "/connection/deny"))))))

(deftest the-connection-requests-routes-are-addressee-only
  (let [repository (repository)]
    (repo/request-connection repository bob alice)
    (testing "the signed-in addressee sees the queue"
      (let [response (call repository alice
                           (mock/request :get "/users/me/connection-requests"))]
        (is (= 200 (:status response)))
        (is (str/includes? (str (h/html (:body response))) "Bob Brown"))))
    (testing "anonymous visitors are sent to login"
      (let [response (call repository nil
                           (mock/request :get "/users/me/connection-requests"))]
        (is (= 302 (:status response)))
        (is (str/includes? (get-in response [:headers "Location"]) "/login"))))
    (testing "someone else cannot accept or decline the request"
      (is (= 403 (:status (call repository carol
                                (mock/request :post (str "/users/me/connection-requests/"
                                                         bob "/accept"))))))
      (is (= 403 (:status (call repository carol
                                (mock/request :post (str "/users/me/connection-requests/"
                                                         bob "/decline"))))))
      (is (= :pending (:status (repo/find-connection repository bob alice)))))
    (testing "the addressee accepts in place"
      (let [response (call repository alice
                           (mock/request :post (str "/users/me/connection-requests/"
                                                    bob "/accept")))]
        (is (= 303 (:status response)))
        (is (= :accepted (:status (repo/find-connection repository bob alice)))))))
  (testing "the addressee declines in place"
    (let [repository (repository)]
      (repo/request-connection repository bob alice)
      (let [response (call repository alice
                           (mock/request :post (str "/users/me/connection-requests/"
                                                    bob "/decline")))]
        (is (= 303 (:status response)))
        (is (nil? (repo/find-connection repository bob alice))))))
  (testing "bulk routes resolve the session User's queue"
    (let [repository (repository)]
      (repo/request-connection repository bob alice)
      (is (= 303 (:status (call repository alice
                                (mock/request :post "/users/me/connection-requests/accept-all")))))
      (is (= :accepted (:status (repo/find-connection repository bob alice)))))))
