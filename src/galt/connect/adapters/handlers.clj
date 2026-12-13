(ns galt.connect.adapters.handlers
  (:require
   [clojure.string :as str]
   [galt.connect.adapters.presentation.connect :as presentation]
   [galt.connect.domain.use-cases.search :as search]
   [galt.core.adapters.presentation-helpers :as presentation-helpers]
   [galt.core.adapters.sse-helpers :refer [with-sse]]
   [galt.core.infrastructure.web.helpers :refer [get-signals]]
   [galt.core.views.maps :as maps]
   [ring.util.http-status :as http-status]
   [starfederation.datastar.clojure.api :refer [datastar-request?]]))

(def ^:private type-flags [:user :group :event])

(def ^:private default-event-picture "/assets/images/default-event-picture.png")

(def ^:private head-tags
  (maps/globe-head-tags "/assets/js/galt-globe-cluster.js" "/assets/js/connect-globe.js"))

(defn- types-from-signals
  [signals]
  (when (some #(contains? signals %) type-flags)
    (->> type-flags
         (filter #(true? (get signals %)))
         set)))

(defn- command-from
  [req]
  (let [qp (:query-params req)
        params (:params req)
        signals (when (datastar-request? req) (get-signals req))
        patch-mode (or (get qp "patch-mode") (get params :patch-mode))
        limit (or (some-> (or (get qp "limit") (get params :limit) (:limit signals)) str parse-long) 10)
        offset (if (= "inner" patch-mode)
                 0
                 (or (some-> (or (get qp "offset") (get params :offset) (:offset signals)) str parse-long) 0))
        types (types-from-signals signals)
        event-format (some-> (or (:event-format signals) (:eventFormat signals) (:format signals))
                             keyword)
        event-format (when (contains? #{:live :online} event-format) event-format)
        location-label (or (:location-label signals) (:locationLabel signals) (:location signals))
        location-label (when-not (str/blank? location-label) location-label)]
    (cond-> {:query (or (get qp "query") (get params :query) (:query signals) "")
             :limit limit
             :offset offset
             :sort (keyword (or (:sort signals) "relevance"))}
      types (assoc :types types)
      event-format (assoc :event-format event-format)
      location-label (assoc :location-label location-label))))

(defn- hit-href
  [link-for-route hit]
  (when link-for-route
    (let [route (case (:type hit)
                  :user :users/by-id
                  :group :groups/by-id
                  :event :events/by-id
                  nil)]
      (when route
        (link-for-route route {:id (:id hit)})))))

(defn- resolve-image
  [deps hit]
  (let [image-key (:image-key hit)
        asset-url (:asset-url deps)]
    (case (:type hit)
      :user (presentation-helpers/user-avatar-url asset-url image-key)
      :event (or (when (and image-key asset-url) (asset-url image-key))
                 default-event-picture)
      (when (and image-key asset-url) (asset-url image-key)))))

(defn- with-links
  [deps hit]
  (let [image (resolve-image deps hit)]
    (cond-> (assoc hit :href (hit-href (:link-for-route deps) hit))
      image (assoc :image image))))

(defn- send-results!
  [send! presentation-data patch-mode]
  (send! :html (if (= "inner" patch-mode)
                 (presentation/hit-fragment (:hits presentation-data))
                 (map presentation/hit-card (:hits presentation-data)))
         {:selector "#connect-hits"
          :patch-mode patch-mode})
  (send! :html (presentation/results-count (:total presentation-data))
         {:selector "#connect-count"
          :patch-mode "inner"})
  (doseq [t type-flags]
    (send! :html (str (get (:counts presentation-data) t 0))
           {:selector (str "#connect-count-" (name t))
            :patch-mode "inner"}))
  (send! :html (presentation/globe-data
                (presentation/globe-points (get-in presentation-data [:globe :hits])))
         {:selector "#connect-globe-data"
          :patch-mode "outer"})
  (send! :html (presentation/globe-count
                (get-in presentation-data [:globe :mapped] 0)
                (get-in presentation-data [:globe :unmapped] 0))
         {:selector "#connect-globe-count"
          :patch-mode "inner"}))

(defn show-connect
  [{:keys [render layout] :as deps} req]
  (let [command (command-from req)
        patch-mode (or (get-in req [:query-params "patch-mode"])
                       (get-in req [:params :patch-mode])
                       "append")
        [_status presentation-data] (search/search deps command)
        presentation-data (-> presentation-data
                              (update :hits #(mapv (partial with-links deps) %))
                              (update-in [:globe :hits] #(mapv (partial with-links deps) %)))
        labels (when-not (datastar-request? req)
                 (:labels (second (search/location-labels deps))))]
    (if (datastar-request? req)
      (with-sse req
        (fn [send!]
          (send-results! send! presentation-data patch-mode)
          (send! :signals {:offset (+ (:offset command) (:limit command))
                           :limit (:limit command)})))
      {:status http-status/ok
       :body (-> {:content (presentation/present
                            (assoc presentation-data
                                   :query (:query command)
                                   :types (:types command)
                                   :event-format (:event-format command)
                                   :location-label (:location-label command)
                                   :sort (:sort command)
                                   :labels labels
                                   :limit (:limit command)
                                   :next-offset (+ (:offset command) (:limit command))))
                   :head-tags head-tags}
              layout
              render)})))
