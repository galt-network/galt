(ns galt.core.infrastructure.web.routes
  (:require
    [galt.core.infrastructure.web.middleware :as middleware]
    [galt.core.infrastructure.web.db-session-store :as db-session-store]
    [galt.core.adapters.handlers :as core-handlers]
    [reitit.core]
    [reitit.ring :as rr]
    [ring.middleware.cors :refer [wrap-cors]]
    [ring.middleware.content-type :refer [wrap-content-type]]
    [ring.middleware.session :refer [wrap-session]]
    [ring.middleware.keyword-params :refer [wrap-keyword-params]]
    [ring.middleware.params :refer [wrap-params]]
    [ring.middleware.multipart-params :refer [wrap-multipart-params]]
    ))

(defn- wrap-asset-cache
  [handler]
  (fn [req]
    (when-let [response (handler req)]
      (assoc-in response [:headers "Cache-Control"] "public, max-age=86400"))))

(defn router
  [deps]
  (let [with-layout (:with-layout deps)
        with-new-layout (:with-new-layout deps)
        with-deps-layout (partial with-layout deps)
        with-deps-new-layout (partial with-new-layout deps)]
    (rr/router
      [["/health" {:name :health
                   :get (fn [_]
                          {:status 200
                           :headers {"content-type" "text/plain"}
                           :body "ok"})}]
       ["/" {:id :home
             :get (with-deps-new-layout core-handlers/view-landing)}]
       ["/about" {:id :about
                  :name :about
                  :get (with-deps-new-layout core-handlers/view-about)}]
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
                                  (wrap-content-type ,,, {:mime-types {"cljs" "application/x-scittle"}})
                                  (wrap-asset-cache ,,,))}]])))

(defn handler
  [session-store router {:keys [max-upload-bytes root-url find-user-by-id]}]
  (-> (rr/ring-handler router nil)
      (middleware/wrap-auth ,,, router {:find-user-by-id find-user-by-id})
      middleware/wrap-with-logger
      middleware/wrap-method-override
      wrap-keyword-params
      wrap-params
      (wrap-multipart-params (if max-upload-bytes {:max-file-size max-upload-bytes} {}))
      middleware/wrap-sliding-session-cookie
      (wrap-session ,,, {:store session-store
                         :cookie-attrs (db-session-store/cookie-attrs root-url)})))

(defn merge-routers [& routers]
  (reitit.core/router
     (apply merge (map reitit.core/routes routers))
     (apply merge (map reitit.core/options routers))))
