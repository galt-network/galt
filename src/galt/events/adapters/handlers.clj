(ns galt.events.adapters.handlers
  (:require
   [galt.core.adapters.number-helpers :refer [->int]]
   [galt.core.adapters.sse-helpers :refer [with-sse]]
   [galt.core.adapters.time-helpers :as th]
   [galt.core.adapters.url-helpers :refer [add-query-params]]
   [galt.events.adapters.presentation.list-events :as presentation.list-events]
   [galt.events.adapters.presentation.new-event :as presentation.new-event]
   [galt.events.adapters.presentation.show-event :as presentation.show-event]
   [galt.core.views.datastar-helpers :refer [d*-backend-action]]
   [galt.events.domain.event :as event-domain]
   [galt.events.domain.event-repository :as er]
   [galt.groups.adapters.handlers :refer [head-tags-for-maps]]
   [galt.locations.domain.location-repository :as lr]
   [ring.util.http-status :as http-status]
   [galt.core.infrastructure.web.helpers :refer [get-signals]]
   [starfederation.datastar.clojure.api :refer [datastar-request?]]))

(defn new-event
  [{:keys [render layout location-repo]} _req]
  (let [model {:countries (lr/all-countries location-repo)}]
    {:status http-status/ok
     :body (-> {:content (presentation.new-event/present model)
                :head-tags head-tags-for-maps}
               layout
               render)}))

(defn create
  [{:keys [render gen-uuid add-event-use-case event-repo layout asset-key]} req]
  (let [params (get req :params)
        publish-at (th/parse-form-datetime (:publish-at params))
        location {:name (:location-name params)
                  :latitude (some-> (:latitude params) parse-double)
                  :longitude (some-> (:longitude params) parse-double)
                  :country-code (:country-code params)
                  :city-id (->int (:city-id params))}
        event (cond-> {:id (gen-uuid)
                       :name (:name params)
                       :description (:description params)
                       :author-id (get-in req [:session :user-id])
                       :start-time (th/parse-form-datetime (:start-time params))
                       :end-time (th/parse-form-datetime (:end-time params))
                       :picture (asset-key (:uploaded-url params))
                       :type (:type params)}
                publish-at (assoc :publish-at publish-at))
        [_status _result] (add-event-use-case {:event event :location location})
        events (er/list-events event-repo {})]
    {:status http-status/created :body (-> {:events events} presentation.list-events/present layout render)}))

(defn add-event-links
  [deps event]
  (assoc event :event-link ((:link-for-route deps) :events/by-id {:id (:id event)})))

; TODO refactor so that use-case query params are sent only once (to avoid discrepancies)
(defn list-events
  [{:keys [render list-events-use-case layout asset-url] :as deps} req]
  (if (datastar-request? req)
    (with-sse req
      (fn [send!]
        (let [signals (get-signals req)
              patch-mode (get-in req [:params :patch-mode])
              limit (if (= patch-mode "inner") 5 (get signals :limit 5))
              offset (if (= patch-mode "inner") 0 (get signals :offset 0))
              next-offset (+ limit offset)
              [start-time end-time] (th/period-range (keyword (:period signals)))
              type (:type signals)
              command {:limit limit :offset offset :from-date start-time :to-date end-time :type type}
              [_status result] (list-events-use-case command)
              model (map (fn [e] (-> (add-event-links deps e) (update :author-avatar asset-url)))
                          result)]
          (send! :html (map presentation.list-events/event-card model) {:selector "#event-cards"
                                                                         :patch-mode patch-mode})
          (send! :signals {:offset next-offset :limit limit}))))
    (let [limit 5
          offset 0
          [start-time end-time] (th/period-range :all)
          [_status result] (list-events-use-case {:limit limit
                                                 :offset offset
                                                 :from-date start-time
                                                 :to-date end-time})
          model {:new-event-href ((:link-for-route deps) :events/new)
                 :events (map (fn [e] (-> (add-event-links deps e) (update :author-avatar asset-url)))
                              result)
                 :initial-signals "{offset: 5, limit: 5}"
                 :offset offset
                 :limit limit}]
      {:status http-status/ok
       :body (-> model presentation.list-events/present layout render)})))

(defn- event-page
  [{:keys [event-repo clock link-for-route layout render]} req event error]
  (let [event-id (:id event)
        user-id (get-in req [:session :user-id])
        comments-url (link-for-route :comments {:entity-id event-id :entity-type "events"})
        model {:event event
               :comment-action (d*-backend-action comments-url :get)
               :going-count (er/count-going event-repo event-id)
               :rsvp (when user-id (er/find-rsvp event-repo event-id user-id))
               :signed-in? (some? user-id)
               :ended? (event-domain/ended? event (clock))
               :rsvp-action (link-for-route :events/rsvp {:id event-id})
               :error error}]
    (-> model presentation.show-event/present layout render)))

(defn- error-page
  [{:keys [content layout render]} message]
  (-> [:div.notification.is-danger message] content layout render))

(defn- login-redirect
  [req]
  {:status http-status/found
   :headers {"Location" (add-query-params "/login" {:return_to (or (:uri req) "/")})}})

(defn- valid-companions
  [value]
  (when (or (string? value) (integer? value))
    (let [companions (->int value)]
      (when (and (integer? companions)
                 (<= 0 companions 9))
        companions))))

(defn show-event
  [{:keys [event-repo] :as deps} req]
  (let [event-id (parse-uuid (get-in req [:path-params :id]))
        event (when event-id (er/get-event event-repo event-id))]
    (if event
      {:status http-status/ok :body (event-page deps req event nil)}
      {:status http-status/not-found :body (error-page deps "Event not found.")})))

(defn set-rsvp
  [{:keys [event-repo clock link-for-route] :as deps} req]
  (if-let [user-id (get-in req [:session :user-id])]
    (let [event-id (parse-uuid (get-in req [:path-params :id]))
          event (when event-id (er/get-event event-repo event-id))
          companions (valid-companions (get-in req [:params :companions]))]
      (cond
        (nil? event)
        {:status http-status/not-found :body (error-page deps "Event not found.")}

        (event-domain/ended? event (clock))
        {:status http-status/bad-request
         :body (event-page deps req event "This Event has ended.")}

        (nil? companions)
        {:status http-status/bad-request
         :body (event-page deps req event "Companions must be a whole number from 0 to 9.")}

        :else
        (do
          (er/save-rsvp event-repo {:event-id event-id
                                    :user-id user-id
                                    :companions companions})
          {:status http-status/see-other
           :headers {"Location" (link-for-route :events/by-id {:id event-id})}})))
    (login-redirect req)))

(defn cancel-rsvp
  [{:keys [event-repo clock link-for-route] :as deps} req]
  (if-let [user-id (get-in req [:session :user-id])]
    (let [event-id (parse-uuid (get-in req [:path-params :id]))
          event (when event-id (er/get-event event-repo event-id))]
      (cond
        (nil? event)
        {:status http-status/not-found :body (error-page deps "Event not found.")}

        (event-domain/ended? event (clock))
        {:status http-status/bad-request
         :body (event-page deps req event "This Event has ended.")}

        :else
        (do
          (er/cancel-rsvp event-repo event-id user-id)
          {:status http-status/see-other
           :headers {"Location" (link-for-route :events/by-id {:id event-id})}})))
    (login-redirect req)))
