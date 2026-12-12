(ns galt.connections.adapters.handlers-test
  (:require
   [charred.api :as charred]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.connections.adapters.handlers :as handlers]
   [galt.connections.adapters.memory-connection-repository :as memory]
   [galt.connections.domain.connection-repository :as repo]
   [galt.connections.domain.use-cases.accept :as accept]
   [galt.connections.domain.use-cases.bulk :as bulk]
   [galt.connections.domain.use-cases.connect :as connect]
   [galt.connections.domain.use-cases.deny :as deny]
   [galt.connections.domain.use-cases.people :as people]
   [galt.core.adapters.sse-helpers :as sse]
   [hiccup2.core :as h]
   [ring.mock.request :as mock]))

(def alice #uuid "01900000-0000-7000-8000-000000000101")
(def bob #uuid "01900000-0000-7000-8000-000000000102")
(def carol #uuid "01900000-0000-7000-8000-000000000103")
(def dave #uuid "01900000-0000-7000-8000-000000000104")
(def eve #uuid "01900000-0000-7000-8000-000000000105")
(def frank #uuid "01900000-0000-7000-8000-000000000106")
(def grace #uuid "01900000-0000-7000-8000-000000000107")
(def heidi #uuid "01900000-0000-7000-8000-000000000108")

(def users
  {alice {:id alice :name "Alice Adams" :handle "alice" :avatar nil}
   bob {:id bob :name "Bob Brown" :handle "bob" :avatar "bob.png"}
   carol {:id carol :name "Carol Clark" :handle "carol" :avatar nil}
   dave {:id dave :name "Dave Davis" :handle "dave" :avatar nil}
   eve {:id eve :name "Eve Evans" :handle "eve" :avatar nil}
   frank {:id frank :name "Frank Foster" :handle "frank" :avatar nil}
   grace {:id grace :name "Grace Green" :handle "grace" :avatar nil}
   heidi {:id heidi :name "Heidi Hall" :handle "heidi" :avatar nil}})

(defn- link-for-route
  [route params]
  (case route
    :users.connections/connect (str "/users/" (:id params) "/connect")
    :users.connections/accept (str "/users/" (:id params) "/connection/accept")
    :users.connections/deny (str "/users/" (:id params) "/connection/deny")
    :users.connections/people (str "/users/" (:id params) "/connections/people")
    :users/by-id (str "/users/" (:id params))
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
   :find-user-by-id (fn [id] (get users id))
   :asset-url (fn [key] (str "/files/" key))
   :link-for-route link-for-route})

(defn- capture-sse
  [_req send-cb]
  (let [sent (atom [])]
    (send-cb (fn [& args] (swap! sent conj (vec args))))
    {:status 200 :body @sent}))

(defn- datastar-request
  ([method uri owner-id session]
   (datastar-request method uri owner-id session {}))
  ([method uri owner-id session signals]
   (-> (mock/request method uri)
       (mock/header "datastar-request" "true")
       (assoc :session session
              :path-params {:id (str owner-id)}
              :query-params {"datastar" (charred/write-json-str signals)}))))

(defn- request
  ([method uri owner-id session]
   (assoc (mock/request method uri)
          :session session
          :path-params {:id (str owner-id)})))

(defn- patch-html
  [response selector]
  (->> (:body response)
       (keep (fn [[type data opts]]
               (when (and (= :html type) (= selector (:selector opts)))
                 (str (h/html data)))))
       first))

(defn- all-patch-html
  [response]
  (->> (:body response)
       (keep (fn [[type data _opts]] (when (= :html type) (str (h/html data)))))
       (apply str)))

(defn- sent-signals
  [response]
  (apply merge (keep (fn [[type data _opts]] (when (= :signals type) data)) (:body response))))

(defn- people-count
  [html]
  (some-> (re-find #"connections-people-count[^>]*>(\d+)<" html) second parse-long))

(deftest connect-creates-a-pending-request-and-patches-the-banner
  (let [repository (repository)
        response (with-redefs [sse/with-sse capture-sse]
                   (handlers/connect-profile (deps repository)
                                             (datastar-request :post "/users/x/connect" bob
                                                               {:user-id alice})))]
    (is (= 200 (:status response)))
    (is (= :pending (:status (repo/find-connection repository alice bob))))
    (let [banner (patch-html response "#profile-connection-action")]
      (is (str/includes? banner "Pending"))
      (is (not (str/includes? banner "Connect</span>"))))
    (is (nil? (patch-html response "#connections-people-results")))))

(deftest connecting-to-a-user-who-already-asked-promotes-the-pair
  (let [repository (repository)]
    (repo/request-connection repository bob alice)
    (let [response (with-redefs [sse/with-sse capture-sse]
                     (handlers/connect-profile (deps repository)
                                               (datastar-request :post "/users/x/connect" bob
                                                                 {:user-id alice})))]
      (is (= :accepted (:status (repo/find-connection repository alice bob))))
      (is (str/includes? (patch-html response "#profile-connection-action") "Connected"))
      (testing "the owner's People list and count are refreshed"
        (is (str/includes? (patch-html response "#connections-people-results") "Alice Adams"))
        (is (= 1 (people-count (patch-html response "#connections-people-tab"))))))))

(deftest accepting-a-request-connects-the-pair-and-refreshes-people
  (let [repository (repository)]
    (repo/request-connection repository alice bob)
    (let [response (with-redefs [sse/with-sse capture-sse]
                     (handlers/accept-profile-connection
                      (deps repository)
                      (datastar-request :post "/users/x/connection/accept" alice
                                        {:user-id bob})))]
      (is (= :accepted (:status (repo/find-connection repository alice bob))))
      (is (str/includes? (patch-html response "#profile-connection-action") "Connected"))
      (is (str/includes? (patch-html response "#connections-people-results") "Bob Brown"))
      (is (= 1 (people-count (patch-html response "#connections-people-tab"))))
      (is (some? (patch-html response "#common-connections-switch"))))))

(deftest accepting-a-request-you-did-not-receive-is-rejected
  (let [repository (repository)]
    (repo/request-connection repository alice bob)
    (testing "a third User cannot accept"
      (is (= 403 (:status (handlers/accept-profile-connection
                           (deps repository)
                           (request :post "/users/x/connection/accept" alice
                                    {:user-id carol}))))))
    (testing "the requester cannot accept their own request"
      (is (= 403 (:status (handlers/accept-profile-connection
                           (deps repository)
                           (request :post "/users/x/connection/accept" carol
                                    {:user-id alice}))))))
    (testing "anonymous visitors are rejected"
      (is (= 401 (:status (handlers/accept-profile-connection
                           (deps repository)
                           (request :post "/users/x/connection/accept" alice {}))))))
    (is (= :pending (:status (repo/find-connection repository alice bob))))))

(deftest self-connect-and-anonymous-connect-are-rejected
  (let [repository (repository)]
    (is (= 403 (:status (handlers/connect-profile
                         (deps repository)
                         (request :post "/users/x/connect" alice {:user-id alice})))))
    (is (= 401 (:status (handlers/connect-profile
                         (deps repository)
                         (request :post "/users/x/connect" bob {})))))
    (is (nil? (repo/find-connection repository alice bob)))))

(deftest an-invalid-profile-id-is-a-bad-request
  (let [repository (repository)
        response (handlers/connect-profile (deps repository)
                                           (assoc (mock/request :post "/users/nope/connect")
                                                  :session {:user-id alice}
                                                  :path-params {:id "nope"}))]
    (is (= 400 (:status response)))))

(deftest denying-a-request-deletes-it-and-returns-the-connect-control
  (let [repository (repository)]
    (repo/request-connection repository alice bob)
    (let [response (with-redefs [sse/with-sse capture-sse]
                     (handlers/deny-profile-connection
                      (deps repository)
                      (datastar-request :post "/users/x/connection/deny" alice
                                        {:user-id bob})))]
      (is (nil? (repo/find-connection repository alice bob)))
      (is (str/includes? (patch-html response "#profile-connection-action") "Connect"))))
  (testing "a non-datastar decline redirects to the profile"
    (let [repository (repository)]
      (repo/request-connection repository alice bob)
      (let [response (handlers/deny-profile-connection
                      (deps repository)
                      (request :post "/users/x/connection/deny" alice {:user-id bob}))]
        (is (= 303 (:status response)))
        (is (= (str "/users/" alice) (get-in response [:headers "Location"])))))))

(deftest bulk-actions-resolve-incoming-requests
  (let [repository (repository)]
    (repo/request-connection repository alice bob)
    (repo/request-connection repository carol bob)
    (is (= 303 (:status (handlers/accept-all-connection-requests
                         (deps repository)
                         (request :post "/users/me/connection-requests/accept-all" nil
                                  {:user-id bob})))))
    (is (= :accepted (:status (repo/find-connection repository alice bob))))
    (is (= :accepted (:status (repo/find-connection repository carol bob))))
    (repo/request-connection repository dave bob)
    (is (= 303 (:status (handlers/deny-all-connection-requests
                         (deps repository)
                         (request :post "/users/me/connection-requests/deny-all" nil
                                  {:user-id bob})))))
    (is (nil? (repo/find-connection repository dave bob))))
  (is (= 401 (:status (handlers/accept-all-connection-requests
                       (deps (repository))
                       (request :post "/users/me/connection-requests/accept-all" nil {}))))))

(deftest people-tab-page-renders-cards-with-links-and-the-default-avatar
  (let [repository (repository)]
    (repo/request-connection repository bob alice)
    (repo/accept-connection repository bob alice)
    (let [response (handlers/show-profile-people (deps repository)
                                                 (request :get "/users/x/connections/people" alice {}))
          body (str (h/html (:body response)))]
      (is (= 200 (:status response)))
      (is (= 1 (people-count body)))
      (is (str/includes? body "Filter by name or @handle..."))
      (is (str/includes? body "Bob Brown"))
      (is (str/includes? body "@bob"))
      (is (str/includes? body (str "/users/" bob)))
      (is (str/includes? body "/files/bob.png"))
      (is (not (str/includes? body "handshake")))
      (is (not (str/includes? body "Common connections"))))))

(deftest people-search-matches-name-and-handle-and-updates-the-tab
  (let [repository (repository)]
    (doseq [other [bob carol]]
      (repo/request-connection repository other alice)
      (repo/accept-connection repository other alice))
    (testing "an @Handle is stripped server-side"
      (let [response (with-redefs [sse/with-sse capture-sse]
                       (handlers/show-profile-people
                        (deps repository)
                        (datastar-request :get "/users/x/connections/people" alice {}
                                          {"connectionsQuery" "@BOB"
                                           "connectionsOffset" 0})))]
        (is (= 1 (people-count (patch-html response "#connections-people-tab"))))
        (is (str/includes? (patch-html response "#connections-people-results") "Bob Brown"))
        (is (not (str/includes? (patch-html response "#connections-people-results") "Carol Clark")))))
    (testing "a display name matches"
      (let [response (with-redefs [sse/with-sse capture-sse]
                       (handlers/show-profile-people
                        (deps repository)
                        (datastar-request :get "/users/x/connections/people" alice {}
                                          {"connectionsQuery" "Carol"
                                           "connectionsOffset" 0})))]
        (is (str/includes? (patch-html response "#connections-people-results") "Carol Clark"))))
    (testing "a missing match shows the empty state"
      (let [response (with-redefs [sse/with-sse capture-sse]
                       (handlers/show-profile-people
                        (deps repository)
                        (datastar-request :get "/users/x/connections/people" alice {}
                                          {"connectionsQuery" "Nobody"
                                           "connectionsOffset" 0})))]
        (is (str/includes? (patch-html response "#connections-people-results")
                           "No matching connections found."))))))

(deftest people-show-mutual-markers-and-the-common-switch-only-for-another-viewer
  (let [repository (repository)]
    (doseq [other [bob carol]]
      (repo/request-connection repository other alice)
      (repo/accept-connection repository other alice))
    (repo/request-connection repository carol bob)
    (repo/accept-connection repository carol bob)
    (testing "viewer Bob is mutual with Carol, but the switch is not on the owner's own profile"
      (let [response (with-redefs [sse/with-sse capture-sse]
                       (handlers/show-profile-people
                        (deps repository)
                        (datastar-request :get "/users/x/connections/people" alice
                                          {:user-id bob} {})))]
        (is (str/includes? (patch-html response "#connections-people-results") "handshake"))
        (is (str/includes? (patch-html response "#common-connections-switch") "Common connections"))))
    (testing "the Common filter narrows people and the count"
      (let [response (with-redefs [sse/with-sse capture-sse]
                       (handlers/show-profile-people
                        (deps repository)
                        (datastar-request :get "/users/x/connections/people" alice
                                          {:user-id bob}
                                          {"connectionsCommonOnly" true
                                           "connectionsOffset" 0})))]
        (is (= 1 (people-count (patch-html response "#connections-people-tab"))))
        (is (str/includes? (patch-html response "#connections-people-results") "Carol Clark"))
        (is (not (str/includes? (patch-html response "#connections-people-results") "Bob Brown")))))
    (testing "the owner sees no handshakes or switch"
      (let [response (with-redefs [sse/with-sse capture-sse]
                       (handlers/show-profile-people
                        (deps repository)
                        (datastar-request :get "/users/x/connections/people" alice
                                          {:user-id alice} {})))]
        (is (not (str/includes? (patch-html response "#connections-people-results") "handshake")))
        (is (nil? (patch-html response "#common-connections-switch")))))))

(deftest people-paginate-six-at-a-time
  (let [repository (repository)]
    (doseq [other [bob carol dave eve frank grace heidi]]
      (repo/request-connection repository other alice)
      (repo/accept-connection repository other alice))
    (testing "the first page signals the next offset"
      (let [response (with-redefs [sse/with-sse capture-sse]
                       (handlers/show-profile-people
                        (deps repository)
                        (datastar-request :get "/users/x/connections/people" alice {} {})))]
        (is (= 6 (:connectionsOffset (sent-signals response))))
        (is (false? (:connectionsExhausted (sent-signals response))))
        (is (= 6 (count (re-seq #"<a " (patch-html response "#connections-people-results"))))
            "six cards are rendered")))
    (testing "append mode uses the offset signal and appends the next page"
      (let [response (with-redefs [sse/with-sse capture-sse]
                       (handlers/show-profile-people
                        (deps repository)
                        (-> (datastar-request
                             :get "/users/x/connections/people" alice {}
                             {"connectionsOffset" 6})
                            (assoc-in [:query-params "patch-mode"] "append"))))]
        (is (str/includes? (patch-html response "#connections-people-grid") "Heidi Hall"))
        (is (= 7 (:connectionsOffset (sent-signals response))))
        (is (true? (:connectionsExhausted (sent-signals response))))))))

(deftest the-me-people-endpoint-uses-the-session-user
  (let [repository (repository)]
    (repo/request-connection repository bob alice)
    (repo/accept-connection repository bob alice)
    (let [response (handlers/show-profile-people
                    (deps repository)
                    (assoc (mock/request :get "/users/me/connections/people")
                           :session {:user-id alice}
                           :path-params {:id "me"}))]
      (is (= 200 (:status response)))
      (is (str/includes? (str (h/html (:body response))) "Bob Brown")))
    (is (= 401 (:status (handlers/show-profile-people
                         (deps repository)
                         (assoc (mock/request :get "/users/me/connections/people")
                                :session {}
                                :path-params {:id "me"})))))))

(deftest connection-actions-redirect-browsers-that-do-not-use-datastar
  (let [repository (repository)
        response (handlers/connect-profile (deps repository)
                                           (request :post "/users/x/connect" bob
                                                    {:user-id alice}))]
    (is (= 303 (:status response)))
    (is (= (str "/users/" bob) (get-in response [:headers "Location"])))
    (is (= :pending (:status (repo/find-connection repository alice bob))))))
