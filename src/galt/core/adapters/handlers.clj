(ns galt.core.adapters.handlers
  (:require
   [clojure.string :as str]
   [galt.core.adapters.sse-helpers :refer [with-sse]]
   [galt.core.infrastructure.web.live-connections :as live-connections]
   [galt.core.infrastructure.web.sse-connection-store :refer [add-connection
                                                               remove-connection]]
   [galt.core.views.about-page :as about-page]
   [galt.core.views.landing-page :as landing-page]
   [starfederation.datastar.clojure.adapter.http-kit :refer [->sse-response
                                                              on-close
                                                              on-open]]
   [starfederation.datastar.clojure.api :as d*]
   [starfederation.datastar.clojure.api.sse :as d*-sse]))

(defn view-landing
  [{:keys [render layout landing-page-use-case layout-model] :as deps} req]
  (let [user-id (get-in req [:session :user-id])
        [status result] (landing-page-use-case {:user-id user-id})
        with-links (fn [items route]
                     (map #(assoc % :href ((:link-for-route deps) route {:id (:id %)}))
                          items))]
    (case status
      :ok
      (let [model (merge result
                         {:authenticated? (some? user-id)
                          :user (get-in layout-model [:navbar :user])
                          :groups-href ((:link-for-route deps) :groups)
                          :users-href ((:link-for-route deps) :users)
                          :events-href ((:link-for-route deps) :events)
                          :map-href "/world-map"
                          :login-href "/login"
                          :recent-groups (with-links (:recent-groups result) :groups/by-id)
                          :recent-posts (with-links (:recent-posts result) :posts/by-id)
                          :recent-events (with-links (:recent-events result) :events/by-id)
                          :my-groups (when user-id
                                       (with-links (:my-groups result) :groups/by-id))})]
        {:status 200
         :body (render (layout {:content (landing-page/page model)}))})
      {:status 500
       :body (render (layout {:content (landing-page/page {})}))})))

(defn view-about
  [{:keys [render layout]} _req]
  {:status 200
   :body (-> {:page-title "About" :content (about-page/page)} layout render)})

(defn serve-file
  [{:keys [file-storage]} req]
  (let [file-path (get-in req [:path-params :path])]
    ((:content-response file-storage) file-path)))

(defn serve-private-asset
  "Proxy route for non-public assets. Streams from the asset store behind
  app auth. Response is short-lived private; public keys may 302 to the
  public CDN base URL."
  [{:keys [file-storage]} req]
  (let [key (get-in req [:path-params :path])
        response ((:content-response file-storage) key)]
    (assoc-in response [:headers "Cache-Control"] "private, max-age=60")))

(defn store-file
  [{:keys [file-storage upload-asset-use-case]} req]
  (let [uploaded-file (get-in req [:multipart-params "uploaded-file"])
        visibility (keyword (or (get-in req [:params :visibility]) "public"))
        owner-user-id (get-in req [:session :user-id])
        module (get-in req [:params :module])
        as (get-in req [:params :as])
        signal (if (and (string? as) (re-matches #"[A-Za-z]+" as))
                 (keyword as)
                 :uploaded-url)
        [status result errors] (upload-asset-use-case
                                {:file uploaded-file
                                 :visibility visibility
                                 :owner-user-id owner-user-id
                                 :module module})]
    (case status
      :ok
      (let [url ((:asset-url file-storage) (:key result))]
        (if (d*/datastar-request? req)
          (with-sse req (fn [send!] (send! :signals {signal url})))
          {:status 201 :body url}))
      (if (d*/datastar-request? req)
        (with-sse req (fn [send!]
                        (send! :notification (str/join ", " errors) :is-danger)))
        {:status 400 :body {:errors errors}}))))

(defn datastar-sse
  [_deps req]
  (let [session-id (get-in req [:cookies "ring-session" :value])
        connection-id (or (get-in req [:query-params "connection-id"]) session-id)]
    (->sse-response
      req
      {on-open (fn [sse]
                 (add-connection connection-id sse))
       on-close (fn [sse _status]
                  (remove-connection connection-id sse))})))

(defn- send-live-event!
  [sse {:keys [type data]}]
  (when (false? (d*-sse/send-event! sse type (vec data)))
    (throw (ex-info "Live connection write failed" {}))))

(defn live-sse
  "One live connection for a visible tab. Kept in the live connection registry,
  indexed by the session User id; anonymous connections are kept too but never
  count as Online."
  [{:keys [live-connections]} req]
  (let [user-id (get-in req [:session :user-id])
        connection-id (atom nil)]
    (->sse-response
      req
      {on-open (fn [sse]
                 (reset! connection-id
                         (live-connections/connect!
                           live-connections
                           {:user-id user-id
                            :send! (partial send-live-event! sse)})))
       on-close (fn [_sse _status]
                  (when-let [id @connection-id]
                    (live-connections/disconnect! live-connections id)))})))
