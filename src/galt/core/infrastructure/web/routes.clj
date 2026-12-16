(ns galt.core.infrastructure.web.routes
  (:require
    [galt.core.infrastructure.web.middleware :as middleware]
    [galt.core.infrastructure.web.db-session-store :as db-session-store]
    [galt.core.adapters.handlers :as core-handlers]
    [reitit.core]
    [reitit.ring :as rr]
    [ring.middleware.cors :refer [wrap-cors]]
    [ring.middleware.cookies :refer [wrap-cookies]]
    [ring.middleware.session :refer [wrap-session]]
    [ring.middleware.keyword-params :refer [wrap-keyword-params]]
    [ring.middleware.params :refer [wrap-params]]
    [ring.middleware.multipart-params :refer [wrap-multipart-params]]
    [steffan-westcott.clj-otel.api.trace.http :as trace-http]
    ))

(defn- wrap-asset-cache
  [handler]
  (fn [req]
    (when-let [response (handler req)]
      (assoc-in response [:headers "Cache-Control"] "public, max-age=86400"))))

(defn router
  [deps]
  (let [with-new-layout (:with-new-layout deps)
        with-deps-new-layout (partial with-new-layout deps)]
    (middleware/validate-route-telemetry!
     (rr/router
      [["/health" {:name :health
                   :telemetry :off
                   :get (fn [_]
                          {:status 200
                           :headers {"content-type" "text/plain"}
                           :body "ok"})}]
       ["/" {:id :home
             :get (with-deps-new-layout core-handlers/view-landing)}]
       ["/about" {:id :about
                  :name :about
                  :get (with-deps-new-layout core-handlers/view-about)}]
       ["/locale" {:name :locale
                   :post (partial core-handlers/set-locale deps)}]
       ["/live-sse" {:name :live-sse
                     :get (partial core-handlers/live-sse deps)}]
       ["/datastar-sse" {:name :datastar-sse
                         :post (partial core-handlers/datastar-sse deps)}]
       ["/files" {:post {:handler (partial core-handlers/store-file deps)
                         :min-role :user}
                  :put {:handler (partial core-handlers/store-file deps)
                        :min-role :user}}]
       ["/files/*path" {:get (partial core-handlers/serve-file deps)
                        :conflicting true}]
       ["/private-assets/*path" {:get {:handler (partial core-handlers/serve-private-asset deps)
                                       :min-role :user}
                                 :conflicting true}]
       ["/assets/*" {:name :assets
                     :conflicting true
                     :handler (-> (rr/create-resource-handler)
                                  (wrap-cors ,,,
                                            :access-control-allow-origin #".*"
                                            :access-control-allow-methods [:get])
                                  (wrap-asset-cache ,,,))}]]
      {:data {:middleware [trace-http/wrap-reitit-route]}}))))

(defn- import-upload-request?
  [{:keys [uri]}]
  (= "/learn/admin/import" uri))

(defn- wrap-route-multipart-params
  [handler default-opts import-opts]
  (let [default-handler (wrap-multipart-params handler default-opts)
        import-handler (wrap-multipart-params handler import-opts)]
    (fn [req]
      ((if (import-upload-request? req) import-handler default-handler) req))))

(defn handler
  [session-store router {:keys [max-upload-bytes max-import-bytes root-url find-user-by-id]}]
  (middleware/validate-route-telemetry! router)
  (let [default-opts (if max-upload-bytes {:max-file-size max-upload-bytes} {})
        import-opts (if (or max-import-bytes max-upload-bytes)
                      {:max-file-size (or max-import-bytes max-upload-bytes)}
                      {})]
    (-> (rr/ring-handler router (rr/create-default-handler))
        (middleware/wrap-locale ,,, {:find-user-by-id find-user-by-id})
        (middleware/wrap-auth ,,, router {:find-user-by-id find-user-by-id})
        middleware/wrap-with-logger
        middleware/wrap-method-override
        wrap-keyword-params
        wrap-params
        (wrap-route-multipart-params default-opts import-opts)
        middleware/wrap-sliding-session-cookie
        wrap-cookies
        (wrap-session ,,, {:store session-store
                           :cookie-attrs (db-session-store/cookie-attrs root-url)})
        (trace-http/wrap-server-span ,,, {:create-span? true})
        (middleware/wrap-route-telemetry router))))

(defn merge-routers [& routers]
  (middleware/validate-route-telemetry!
   (reitit.core/router
     (apply merge (map reitit.core/routes routers))
     (apply merge (map reitit.core/options routers)))))
