(ns galt.core.infrastructure.web.middleware-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [galt.core.infrastructure.telemetry :as telemetry]
   [galt.core.infrastructure.web.middleware :as middleware]
   [reitit.ring]
   [reitit.core]
   [steffan-westcott.clj-otel.context :as context]
   [taoensso.telemere :as tel])
  (:import
   (io.opentelemetry.api.common Attributes)
   (io.opentelemetry.api.trace SpanKind)
   (io.opentelemetry.sdk.trace.samplers Sampler SamplingDecision)
   (java.util Collections)))

(deftest wrap-auth-test
  (let [always-ok-handler (constantly {:status 200})
        routes [["/login" {:name :login :get always-ok-handler}]
                ["/groups" {:name :groups
                            :min-role :user
                            :get {:handler always-ok-handler :min-role :user}
                            :post {:handler always-ok-handler :min-role :user}}]
                ["/groups/new" {:name :groups/new :post always-ok-handler :min-role :user}]
                ["/explode" {:name :explode :delete always-ok-handler :min-role :admin}]]
        router (reitit.ring/router routes)
        admins #{2}
        find-user-by-id (fn [user-id] {:id user-id :admin (contains? admins user-id)})
        handler (-> (reitit.ring/ring-handler router nil)
                    (middleware/wrap-auth ,,, router {:find-user-by-id find-user-by-id}))
        ->req (fn [method uri session]
                {:request-method method :uri uri :session session})]
    (is (= 200 (:status (handler (->req :get "/login" {})))))
    (is (= 302 (:status (handler (->req :get "/groups" {})))))
    (is (= "/login?return_to=%2Fgroups%3Fx%3D1"
           (get-in (handler {:request-method :get :uri "/groups" :query-string "x=1" :session {}})
                   [:headers "Location"]))
        "anonymous visitors are sent to log in and come back to the page they wanted")
    (is (= 200 (:status (handler (->req :get "/groups" {:user-id 1})))))
    (is (= 302 (:status (handler (->req :post "/groups" {})))))
    (is (= 200 (:status (handler (->req :post "/groups" {:user-id 1})))))
    (is (= 302 (:status (handler (->req :post "/groups/new" {})))))
    (is (= 200 (:status (handler (->req :post "/groups/new" {:user-id 1})))))
    (is (= 302 (:status (handler (->req :delete "/explode" {:user-id 1})))))
    (is (= 200 (:status (handler (->req :delete "/explode" {:user-id 2})))))
    (is (= 302 (:status (handler (->req :delete "/explode" {:user-id 3 :admin true}))))
        "a session flag alone no longer makes an admin")))

(deftest sliding-session-cookie-test
  (let [response ((middleware/wrap-sliding-session-cookie (constantly {:status 200}))
                  {:session/key "k" :uri "/"})
        rotated ((middleware/wrap-sliding-session-cookie
                  (constantly {:status 200 :session {:user-id 1}}))
                 {:session/key "k" :uri "/"})]
    (is (= {} (:session-cookie-attrs response)))
    (is (not (contains? rotated :session-cookie-attrs)))))

(deftest wrap-with-logger-rethrows-original-exception
  (let [boom (ex-info "upload exploded" {:op :put-object})
        handler (middleware/wrap-with-logger (fn [_] (throw boom)))
        caught (try
                 (handler {:uri "/files" :request-method :post :remote-addr "127.0.0.1"})
                 nil
                 (catch Throwable t t))]
    (is (identical? boom caught)
        "the original handler exception must propagate, not a ClassCastException from log-data")))

(deftest route-telemetry-mode-test
  (let [handler (constantly {:status 200})
        router (reitit.ring/router
                 [["/plain" {:get handler}]
                  ["/route-off" {:telemetry :off :get handler :post handler}]
                  ["/method-on" {:telemetry :off :get {:handler handler :telemetry :on}}]
                  ["/method-off" {:telemetry :on :get {:handler handler :telemetry :off}}]
                  ["/method-logs" {:telemetry :traces :get {:handler handler :telemetry :logs}}]])]
    (is (= :on (middleware/route-telemetry-mode router {:uri "/plain" :request-method :get})))
    (is (= :off (middleware/route-telemetry-mode router {:uri "/route-off" :request-method :post})))
    (is (= :on (middleware/route-telemetry-mode router {:uri "/method-on" :request-method :get})))
    (is (= :off (middleware/route-telemetry-mode router {:uri "/method-off" :request-method :get})))
    (is (= :logs (middleware/route-telemetry-mode router {:uri "/method-logs" :request-method :get})))
    (is (= :on (middleware/route-telemetry-mode router {:uri "/missing" :request-method :get})))))

(defn- sampler-decision []
  (let [sampler (telemetry/route-sampler)]
    (.getDecision
      (.shouldSample ^Sampler sampler (context/dyn)
                     "00000000000000000000000000000001" "test-span"
                     SpanKind/INTERNAL (Attributes/empty) (Collections/emptyList)))))

(deftest wrap-route-telemetry-test
  (let [router (reitit.ring/router
                 [["/on" {:telemetry :on :get (fn [_])}]
                  ["/off" {:telemetry :off :get (fn [_])}]
                  ["/traces" {:telemetry :traces :get (fn [_])}]
                  ["/logs" {:telemetry :logs :get (fn [_])}]])
        seen (atom nil)
        handler (middleware/wrap-route-telemetry
                  (fn [request]
                    (reset! seen {:mode (::telemetry/route-mode request)
                                  :signal (tel/with-signal (tel/log! "inner"))
                                  :decision (sampler-decision)})
                    {:status 200})
                  router)]
    (doseq [[uri expected-mode expected-logs? expected-decision]
            [["/on" :on true SamplingDecision/RECORD_AND_SAMPLE]
             ["/off" :off false SamplingDecision/DROP]
             ["/traces" :traces false SamplingDecision/RECORD_AND_SAMPLE]
             ["/logs" :logs true SamplingDecision/DROP]]]
      (handler {:uri uri :request-method :get})
      (is (= expected-mode (:mode @seen)))
      (is (= expected-logs? (get-in @seen [:signal :ctx ::telemetry/logs-enabled?])))
      (is (= expected-decision (:decision @seen))))))

(deftest wrap-with-logger-telemetry-modes-test
  (let [signals (atom [])
        ok (middleware/wrap-with-logger (constantly {:status 200}))]
    (reset! middleware/last-response {:status 418})
    (tel/with-handler :capture-access (fn [signal] (swap! signals conj signal)) {:async nil}
      (do
        (is (= 200 (:status (ok {:uri "/ok" :request-method :get :remote-addr "127.0.0.1"
                                 ::telemetry/route-mode :off}))))
        (is (= 418 (:status @middleware/last-response)))
        (is (= 200 (:status (ok {:uri "/ok" :request-method :get :remote-addr "127.0.0.1"
                                 ::telemetry/route-mode :traces}))))
        (is (= 418 (:status @middleware/last-response)))
        (is (empty? @signals))
        (is (= 200 (:status (ok {:uri "/ok" :request-method :get :remote-addr "127.0.0.1"
                                 ::telemetry/route-mode :logs}))))
        (is (= 200 (:status @middleware/last-response)))
        (is (= 200 (:status (ok {:uri "/ok" :request-method :get :remote-addr "127.0.0.1"}))))
        (is (= 2 (count @signals)))
        (is (every? #(= "GET /ok from 127.0.0.1" (:msg_ %)) @signals))))))

(deftest wrap-with-logger-keeps-local-errors-for-disabled-telemetry
  (let [signals (atom [])
        boom (ex-info "boom" {})
        handler (middleware/wrap-with-logger (fn [_] (throw boom)))
        caught (tel/with-handler :capture-error (fn [signal] (swap! signals conj signal)) {:async nil}
                 (try (handler {:uri "/boom" :request-method :get :remote-addr "127.0.0.1"
                                ::telemetry/route-mode :off})
                      nil
                      (catch Throwable t t)))]
    (is (identical? boom caught))
    (is (= 1 (count @signals)))
    (is (= :warn (:level (first @signals))))
    (is (identical? boom (get-in (first @signals) [:data :error])))))
