(ns galt.core.infrastructure.web.middleware
  (:require
    [starfederation.datastar.clojure.api :as d*]
    [galt.core.adapters.sse-helpers :refer [with-sse]]
    [galt.core.infrastructure.telemetry :as telemetry]
    [galt.shared.translation :as translation]
    [taoensso.telemere :as tel]
    [reitit.core]
    [clojure.string :as str]

    [galt.core.adapters.url-helpers :refer [add-query-params]]))

(def ^:private http-methods
  [:get :head :post :put :delete :connect :options :trace :patch :query])

(defn- validate-route-mode! [path method mode]
  (when (and (some? mode) (not (telemetry/valid-route-mode? mode)))
    (throw (ex-info (str "Invalid :telemetry mode " (pr-str mode)
                         " for route " path
                         (when method (str " " (str/upper-case (name method))))
                         "; expected one of " (pr-str telemetry/route-modes))
                    {:path path :method method :telemetry mode}))))

(defn validate-route-telemetry!
  [router]
  (doseq [[path route] (reitit.core/routes router)]
    (validate-route-mode! path nil (:telemetry route))
    (doseq [method http-methods
            :let [method-data (get route method)]
            :when (map? method-data)]
      (validate-route-mode! path method (:telemetry method-data))))
  router)

(defn route-telemetry-mode
  [router {:keys [uri request-method]}]
  (or (when-let [match (reitit.core/match-by-path router uri)]
        (or (get-in match [:result request-method :data :telemetry])
            (get-in match [:result :data :telemetry])))
      :on))

(defn wrap-route-telemetry
  [handler router]
  (fn [request]
    (let [mode (route-telemetry-mode router request)
          request (assoc request ::telemetry/route-mode mode)]
      (tel/with-ctx {::telemetry/logs-enabled? (telemetry/logs-enabled? mode)}
        (if (telemetry/traces-enabled? mode)
          (handler request)
          (telemetry/with-suppressed-traces #(handler request)))))))

(defn wrap-method-override
  "Adds support for PUT, DELETE and PATCH methods via _method POST(<form>) parameter"
  [handler]
  (fn [request]
    (if (= :post (:request-method request))
      (let [override-method (get-in request [:params :_method])]
        (if (and override-method (#{"PUT" "DELETE" "PATCH"} (str/upper-case override-method)))
          (handler (assoc request :request-method (keyword (str/lower-case override-method))))
          (handler request)))
      (handler request))))

(defn- sufficient-role? [user-role required-role hierarchy]
  (<= (.indexOf hierarchy user-role) (.indexOf hierarchy required-role)))

(defn wrap-auth
  "Routes name the role they need with :min-role. The role is read from the
  signed-in User's row, so a stale session can no longer grant admin."
  [handler router {:keys [find-user-by-id]}]
  (fn [request]
    (let [match (reitit.core/match-by-path router (:uri request))
          method (:request-method request)
          required-role (get-in match [:result method :data :min-role])
          user-id (get-in request [:session :user-id])
          user (when user-id (find-user-by-id user-id))
          role (when user (if (:admin user) :admin :user))]
      (if (sufficient-role? role required-role [:admin :user nil])
        (handler request)
        (let [return-to (str (:uri request) (when-let [query (:query-string request)] (str "?" query)))
              login-url (add-query-params "/login" {:return_to return-to})]
          (if (d*/datastar-request? request)
            (with-sse request (fn [send!] (send! :to-url login-url)))
            {:status 302 :headers {"Location" login-url}}))))))

(defn wrap-locale
  "Resolves the active locale per request: users.locale -> galt-locale cookie -> Accept-Language -> :en."
  [handler {:keys [find-user-by-id]}]
  (fn [request]
    (let [user-id (get-in request [:session :user-id])
          user-locale (when (and user-id find-user-by-id)
                        (:locale (find-user-by-id user-id)))
          cookie-locale (get-in request [:cookies translation/locale-cookie-name :value])
          accept-language (get-in request [:headers "accept-language"])
          locale (translation/resolve-locale {:user-locale user-locale
                                              :cookie-locale cookie-locale
                                              :accept-language accept-language})]
      (handler (assoc request :locale locale)))))

(defn wrap-sliding-session-cookie
  "Sends the session cookie again, with a fresh Max-Age, on every request that
  carries one, so the cookie lives as long as the sliding server-side session."
  [handler]
  (fn [request]
    (let [response (handler request)]
      (if (and (:session/key request)
               (not (or (contains? response :session) (contains? response :session-cookie-attrs))))
        (assoc response :session-cookie-attrs {})
        response))))

(defn- duration-from
  [start-timestamp]
  (- (System/currentTimeMillis) start-timestamp))

(defn- deep-merge
  "Like merge-with merge but keeps the last (rightmost) value when keys
  conflict on non-map values. Used by log-data so that e.g. `:level :info`
  colliding with `:level :warn` yields :warn instead of a ClassCastException
  from `(merge :info :warn)`."
  [& maps]
  (if (every? map? maps)
    (apply merge-with deep-merge maps)
    (last maps)))

(defn- log-data [request start-timestamp final-data]
  (let [route-path (get-in request [:uri])
        session-id (get-in request [:session/key])
        user-id (get-in request [:session :user-id])
        request-method (-> request
                           (get ,,, :request-method)
                           name
                           str/upper-case)
        request-info (str request-method " " route-path " from " (:remote-addr request))
        message request-info
        updated-log-level (if (get-in final-data [:data :error])
                            {:level :warn}
                            {})]
    (deep-merge
      {:level :info
       :msg message
       :data {:duration (duration-from start-timestamp)
              :path route-path
              :session-id session-id
              :user-id user-id}}
      final-data
      updated-log-level)))

; Info about logged out namespace & line number
;  https://cljdoc.org/d/com.taoensso/telemere/1.1.0/api/taoensso.telemere#help:signal-content
(def last-response (atom nil))

(defn wrap-with-logger
  [handler]
  (fn [request]
    (if (re-find #"^/[^/]+/assets/" (or (:uri request) ""))
      (handler request)
      (let [start-timestamp (System/currentTimeMillis)
            finalize-log-data (partial log-data request start-timestamp)]
        (try
          (let [response (handler request)]
            (when (telemetry/logs-enabled? (::telemetry/route-mode request))
              (let [{:keys [level msg data]} (finalize-log-data {:data {:status (:status response)}})]
                (reset! last-response response)
                (tel/log! {:level level :msg msg :data data})))
            response)
          (catch Exception ex
            (let [{:keys [level msg data]} (finalize-log-data {:data {:error ex}})]
              (tel/log! {:level level :msg msg :data data}))
            (throw ex)))))))
