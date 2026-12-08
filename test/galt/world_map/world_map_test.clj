(ns galt.world-map.world-map-test
  (:require
   [clojure.java.io :as io]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.core.infrastructure.web.helpers :as wh]
   [galt.users.domain.user-repository :as ur]
   [galt.world-map.adapters.handlers :as handlers]
   [galt.world-map.external.routes :as routes]
   [is.galt.globo.server :as globo-server]
   [is.galt.globo.server.connections :as globo-connections]
   [is.galt.globo.server.storage :as globo-storage]
   [org.httpkit.server :as hk]
   [reitit.ring :as rr]))

(defn user-repo-stub []
  (reify ur/UserRepository
    (find-user-by-id [_ _] nil)))

(defn user-repo-with-name [name]
  (reify ur/UserRepository
    (find-user-by-id [_ _] (when name {:id "11111111-1111-1111-1111-111111111111" :name name}))))

(defrecord MockChannel [sent]
  hk/Channel
  (open? [_] true)
  (websocket? [_] false)
  (close [_] false)
  (send! [_ data close-after-send?]
    (swap! sent conj data)
    true)
  (on-receive [_ cb] nil)
  (on-ping [_ cb] nil)
  (on-close [_ cb] nil))

(defn test-deps
  [{:keys [storage sse-clients] :or {storage (atom {:users {}
                                                    :map-objects #{}
                                                    :user-connections {}
                                                    :messages []})
                                     sse-clients (atom {})}}]
  (let [globo (globo-server/create-globo
               {:mount-path "/world-map"
                :storage (globo-storage/in-memory-globo-storage storage)
                :connections (globo-connections/in-memory-connection-store sse-clients)})]
    {:globo globo
     :globo-mount-path "/world-map"
     :user-repo (user-repo-stub)
     :render wh/render-html
     :with-layout wh/with-layout
     :asset-url (fn [k] k)
     :asset-key (fn [k] k)}))

(defn test-handler
  [deps]
  (-> (routes/router deps)
      (rr/ring-handler nil)))

(defn ->req
  ([method uri] (->req method uri {}))
  ([method uri req]
   (merge {:request-method method :uri uri} req)))

(deftest world-map-page-test
  (let [handler (test-handler (test-deps {}))
        resp (handler (->req :get "/world-map"))]
    (is (= 200 (:status resp)))
    (let [body (:body resp)]
      (is (str/includes? body "id=\"app\""))
      (is (str/includes? body "id=\"world-map-handle\""))
      (is (str/includes? body "/world-map/assets/js/globo.js"))
      (is (str/includes? body "is.galt.globo.ui.init"))
      (is (str/includes? body "/assets/js/world-map.js"))
      (is (str/includes? body "globo-api-base-url"))
      (is (not (str/includes? body "footer")))
      (is (not (str/includes? body "/live-sse"))))))

(deftest old-navbar-lists-only-ready-pages-test
  (let [body (:body ((test-handler (test-deps {})) (->req :get "/world-map")))]
    (doseq [href ["/connect" "/learn" "/events"]]
      (is (str/includes? body (str "href=\"" href "\"")) href))
    (doseq [href ["/users" "/groups" "/posts" "/world-map"]]
      (is (not (str/includes? body (str "href=\"" href "\""))) href))
    (is (not (str/includes? body "World map")))))

(deftest world-map-assets-test
  (let [handler (test-handler (test-deps {}))]
    (is (= 200 (:status (handler (->req :get "/world-map/assets/css/main.css")))))
    (is (= 200 (:status (handler (->req :get "/world-map/assets/3d/carrot.glb")))))
    (is (= 404 (:status (handler (->req :get "/world-map/assets/nonexistent.js")))))))

(deftest send-message-broadcast-test
  (let [sent (atom [])
        ch (->MockChannel sent)
        storage (atom {:users {"u1" {:id "u1" :name "Bob" :favorites []}}
                       :map-objects #{}
                       :user-connections {"u1" #{:conn1}}
                       :messages []})
        sse-clients (atom {:conn1 ch})
        handler (test-handler (test-deps {:storage storage :sse-clients sse-clients}))
        body "{\"type\":\"broadcast\",\"content\":{}}"
        resp (handler (->req :post "/world-map/send-message"
                             {:body (io/input-stream (.getBytes ^String body))
                              :user-id "u1"}))]
    (is (= 200 (:status resp)))
    (is (= 1 (count @sent)))))

(deftest send-message-error-paths-test
  (let [handler (test-handler (test-deps {}))]
    ;; valid message, no clients -> 404
    (is (= 404 (:status (handler (->req :post "/world-map/send-message"
                                        {:body (io/input-stream (.getBytes "{\"type\":\"broadcast\",\"content\":{}}"))
                                         :user-id "u1"})))))
    ;; invalid message (missing content) -> 400
    (is (= 400 (:status (handler (->req :post "/world-map/send-message"
                                        {:body (io/input-stream (.getBytes "{\"type\":\"broadcast\"}"))
                                         :user-id "u1"})))))
    ;; malformed json -> 400
    (is (= 400 (:status (handler (->req :post "/world-map/send-message"
                                        {:body (io/input-stream (.getBytes "{not json"))
                                         :user-id "u1"})))))))

(defn- globo-storage-atom []
  (atom {:users {} :map-objects #{} :user-connections {} :messages []}))

(defn- name-seeding-deps
  [{:keys [user-name]}]
  (let [storage (globo-storage-atom)]
    {:storage storage
     :globo (globo-server/create-globo
             {:storage (globo-storage/in-memory-globo-storage storage)})
     :user-repo (user-repo-with-name user-name)}))

(defn- seed-name
  [deps user-id]
  ((handlers/wrap-globo-user-name deps (fn [_] {:status 200})) {:user-id user-id}))

(def test-user-id "11111111-1111-1111-1111-111111111111")

(deftest galt-user-name-test
  (testing "the user profile name is used"
    (is (= "Alice" (handlers/galt-user-name
                    (name-seeding-deps {:user-name "Alice"})
                    test-user-id))))
  (testing "nil when no name data exists"
    (is (nil? (handlers/galt-user-name
               (name-seeding-deps {:user-name nil})
               test-user-id))))
  (testing "nil for unparseable user-id"
    (is (nil? (handlers/galt-user-name
               (name-seeding-deps {:user-name "Alice"})
               "u1")))))

(deftest wrap-globo-user-name-seeds-name-test
  (testing "the user name is seeded into globo storage on connection"
    (let [deps (name-seeding-deps {:user-name "Alice"})]
      (seed-name deps test-user-id)
      (is (= "Alice" (get-in @(:storage deps) [:users test-user-id :name])))))
  (testing "nothing is seeded when no name data exists"
    (let [deps (name-seeding-deps {:user-name nil})]
      (seed-name deps test-user-id)
      (is (nil? (get-in @(:storage deps) [:users test-user-id]))))))

(deftest wrap-globo-user-name-skips-anon-test
  (let [deps (name-seeding-deps {:user-name "Alice"})]
    (seed-name deps "anon-123")
    (is (nil? (get-in @(:storage deps) [:users "anon-123"])))))
