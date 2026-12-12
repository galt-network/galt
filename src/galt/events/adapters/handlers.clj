(ns galt.events.adapters.handlers
  (:require
   [clojure.string :as str]
   [galt.core.adapters.number-helpers :refer [->int]]
   [galt.core.adapters.presentation-helpers :as presentation-helpers]
   [galt.core.adapters.sse-helpers :refer [with-sse]]
   [galt.core.adapters.time-helpers :as th]
   [galt.core.adapters.url-helpers :as url-helpers]
   [galt.core.infrastructure.web.helpers :refer [get-signals]]
   [galt.core.views.datastar-helpers :refer [d*-backend-action]]
   [galt.events.adapters.presentation.event-form :as presentation.event-form]
   [galt.events.adapters.presentation.list-events :as presentation.list-events]
   [galt.events.adapters.presentation.show-event :as presentation.show-event]
   [galt.events.domain.event :as event-domain]
   [galt.events.domain.event-repository :as er]
   [galt.groups.domain.group-repository :as gr]
   [galt.locations.domain.location-repository :as lr]
   [galt.users.domain.user-repository :as ur]
   [java-time.api :as jt]
   [ring.util.http-status :as http-status]
   [starfederation.datastar.clojure.api :refer [datastar-request?]]))

(def ^:private default-event-picture "/assets/images/default-event-picture.png")
(def ^:private default-avatar "/assets/images/profile-user-account.svg")
(def ^:private default-user-name "Galt User")

(def ^:private event-map-head-tags
  [[:link {:rel "stylesheet"
           :href "https://unpkg.com/leaflet@1.9.4/dist/leaflet.css"}]
   [:script {:src "https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"}]
   [:script {:src "/assets/js/event-map.js"}]])

(defn- safe-parse-uuid
  [v]
  (cond
    (uuid? v) v
    (and (string? v) (not (str/blank? v))) (parse-uuid (str/trim v))
    :else nil))

(defn- safe-parse-double
  [v]
  (cond
    (number? v) (double v)
    (and (string? v) (not (str/blank? v)))
    (try
      (parse-double (str/trim v))
      (catch Exception _ nil))
    :else nil))

(defn- safe-parse-datetime
  [v]
  (when (and (string? v) (not (str/blank? v)))
    (try
      (th/parse-form-datetime (str/trim v))
      (catch Exception _ nil))))

(defn- format-datetime-local
  [dt]
  (if dt
    (jt/format "yyyy-MM-dd'T'HH:mm" dt)
    ""))

(defn- resolve-picture-url
  [asset-url picture]
  (if (str/blank? picture)
    default-event-picture
    (or (when asset-url (asset-url picture)) picture default-event-picture)))

(defn- resolve-group-avatar
  [asset-url avatar]
  (if (str/blank? avatar)
    default-avatar
    (or (when asset-url (asset-url avatar)) avatar default-avatar)))

(defn- error-page
  [{:keys [layout render]} title message]
  (-> {:page-title title
       :content [:div {:class ["max-w-xl" "mx-auto" "py-16" "text-center"]}
                 [:div {:class ["rounded-xl" "bg-surface-container-low" "border" "border-border"
                                "p-8" "space-y-4"]}
                  [:h1 {:class ["font-headline" "text-headline-md" "text-text-primary"]} title]
                  [:p {:class ["font-body" "text-body-md" "text-on-surface-variant"]} message]
                  [:div {:class ["pt-2"]}
                   [:a {:href "/connect"
                        :class ["inline-flex" "items-center" "gap-2" "px-4" "py-2" "rounded-lg"
                                "bg-surface-container-high" "hover:bg-surface-container-highest"
                                "border" "border-border" "font-label" "text-label-sm"
                                "uppercase" "tracking-wider" "text-text-primary" "transition-colors"]}
                    "Back to Connect"]]]]}
      layout
      render))

(defn- user-group-options
  [group-repo asset-url user-id existing-group-id]
  (let [member-groups (if (and group-repo user-id)
                        (gr/find-groups-by-user group-repo user-id)
                        [])
        existing-group (when (and group-repo existing-group-id
                                  (not-any? #(= (:id %) existing-group-id) member-groups))
                         (let [g (gr/find-group-by-id group-repo existing-group-id)]
                           (when (:id g) g)))
        all-groups (cond-> (vec member-groups)
                     existing-group (conj existing-group))]
    (->> all-groups
         (map (fn [g]
                {:id (str (:id g))
                 :uuid (:id g)
                 :name (:name g)
                 :avatar-url (resolve-group-avatar asset-url (:avatar g))}))
         (sort-by #(str/lower-case (or (:name %) "")))
         vec)))

(defn- sorted-countries
  [location-repo]
  (if location-repo
    (sort-by :name (lr/all-countries location-repo))
    []))

(defn- parse-event-params
  [params]
  (let [raw-type (some-> (:type params) str/trim)
        raw-start (or (:start-time params) "")
        raw-end (or (:end-time params) "")
        raw-publish (or (:publish-at params) "")
        raw-group (or (:group-id params) "")
        join-url (some-> (:join-url params) str/trim)
        picture-url (some-> (:uploaded-url params) str/trim)]
    {:parsed {:name (some-> (:name params) str/trim)
              :description (some-> (:description params) str/trim)
              :type (if (str/blank? raw-type) "live" raw-type)
              :start-time (safe-parse-datetime raw-start)
              :end-time (safe-parse-datetime raw-end)
              :publish-at (safe-parse-datetime raw-publish)
              :join-url (not-empty join-url)
              :group-id (safe-parse-uuid raw-group)
              :picture-url (not-empty picture-url)
              :raw-start-time raw-start
              :raw-end-time raw-end
              :raw-publish-at raw-publish
              :raw-group-id raw-group}
     :values {:name (or (:name params) "")
              :description (or (:description params) "")
              :type (if (str/blank? raw-type) "live" raw-type)
              :join-url (or join-url "")
              :group-id raw-group
              :picture-url (or picture-url "")
              :start-time raw-start
              :end-time raw-end
              :publish-at raw-publish
              :country-code (or (:country-code params) "")
              :city-id (or (:city-id params) "")
              :location-name (or (:location-name params) "")
              :latitude (or (:latitude params) "")
              :longitude (or (:longitude params) "")}}))

(defn- resolve-location
  [location-repo params]
  (let [country-code (not-empty (some-> (:country-code params) str/trim))
        city-id (->int (:city-id params))
        raw-name (not-empty (some-> (:location-name params) str/trim))
        lat (safe-parse-double (:latitude params))
        lng (safe-parse-double (:longitude params))
        country (when (and location-repo country-code)
                  (let [c (lr/find-country-by-code location-repo country-code)]
                    (when (:code c) c)))
        city (when (and location-repo city-id)
               (let [c (lr/find-city-by-id location-repo city-id)]
                 (when (:id c) c)))
        final-lat (or lat (:latitude city) (:latitude country))
        final-lng (or lng (:longitude city) (:longitude country))
        final-country-code (or country-code (:country-code city))
        final-name (or raw-name
                       (:name city)
                       (:name country)
                       (when (and (number? final-lat) (number? final-lng))
                         (format "%.4f, %.4f" final-lat final-lng)))]
    (when (and final-name (number? final-lat) (number? final-lng))
      {:name final-name
       :latitude final-lat
       :longitude final-lng
       :country-code final-country-code
       :city-id city-id})))

(defn- render-event-form
  [{:keys [render layout]} status model]
  {:status status
   :body (-> {:page-title (:page-title model)
              :content (presentation.event-form/present model)
              :head-tags event-map-head-tags}
             layout
             render)})

(defn- create-form-model
  [{:keys [location-repo group-repo asset-url link-for-route]} user-id values errors]
  {:mode :create
   :page-title "Create Event"
   :back-href (or (when link-for-route (link-for-route :connect)) "/connect")
   :back-label "Back to Events"
   :action-url (or (when link-for-route (link-for-route :events)) "/events")
   :http-method "POST"
   :submit-label "Create Event"
   :values values
   :default-picture-url default-event-picture
   :groups (user-group-options group-repo asset-url user-id nil)
   :countries (sorted-countries location-repo)
   :errors errors})

(defn- edit-form-model
  [{:keys [location-repo group-repo asset-url link-for-route]} user-id event values errors]
  (let [event-url (link-for-route :events/by-id {:id (:id event)})]
    {:mode :edit
     :page-title "Edit Event"
     :back-href event-url
     :back-label "Back to Event"
     :action-url event-url
     :http-method "PUT"
     :submit-label "Save Event"
     :values values
     :default-picture-url default-event-picture
     :groups (user-group-options group-repo asset-url user-id (:group-id event))
     :countries (sorted-countries location-repo)
     :errors errors}))

(defn- event->form-values
  [asset-url event location]
  {:name (or (:name event) "")
   :description (or (:description event) "")
   :type (or (not-empty (:type event)) "live")
   :join-url (or (:join-url event) "")
   :group-id (if (:group-id event) (str (:group-id event)) "")
   :picture-url (if (str/blank? (:picture event))
                  ""
                  (or (when asset-url (asset-url (:picture event))) (:picture event) ""))
   :start-time (format-datetime-local (:start-time event))
   :end-time (format-datetime-local (:end-time event))
   :publish-at (format-datetime-local (:publish-at event))
   :country-code (or (:country-code location) "")
   :city-id (if (:city-id location) (str (:city-id location)) "")
   :location-name (or (:name location) "")
   :latitude (if (number? (:latitude location)) (str (:latitude location)) "")
   :longitude (if (number? (:longitude location)) (str (:longitude location)) "")})

(defn new-event
  [deps req]
  (let [user-id (get-in req [:session :user-id])]
    (render-event-form deps
                       http-status/ok
                       (create-form-model deps user-id {:type "live"} {}))))

(defn create
  [{:keys [gen-uuid add-event-use-case asset-key location-repo group-repo asset-url link-for-route] :as deps} req]
  (let [user-id (get-in req [:session :user-id])
        params (get req :params)
        {:keys [parsed values]} (parse-event-params params)
        groups (user-group-options group-repo asset-url user-id nil)
        errors (event-domain/validate-event parsed {:allowed-group-ids (set (map :uuid groups))})]
    (if (seq errors)
      (render-event-form deps
                         http-status/bad-request
                         (create-form-model deps user-id values errors))
      (let [event-id (gen-uuid)
            live? (= "live" (:type parsed))
            location (when live? (resolve-location location-repo params))
            event {:id event-id
                   :name (:name parsed)
                   :description (:description parsed)
                   :author-id user-id
                   :group-id (:group-id parsed)
                   :start-time (:start-time parsed)
                   :end-time (:end-time parsed)
                   :publish-at (:publish-at parsed)
                   :picture (when-let [u (:picture-url parsed)] (asset-key u))
                   :type (:type parsed)
                   :join-url (when-not live? (:join-url parsed))}
            [_status created] (add-event-use-case {:event event :location location})
            target-id (or (:id created) event-id)]
        {:status http-status/see-other
         :headers {"Location" (link-for-route :events/by-id {:id target-id})}}))))

(defn edit-event
  [{:keys [event-repo location-repo asset-url] :as deps} req]
  (let [event-id (safe-parse-uuid (get-in req [:path-params :id]))
        event (when event-id (er/get-event event-repo event-id))
        user-id (get-in req [:session :user-id])]
    (cond
      (nil? event)
      {:status http-status/not-found
       :body (error-page deps "Event Not Found" "The event you are looking for could not be found.")}

      (not= (:author-id event) user-id)
      {:status http-status/forbidden
       :body (error-page deps "Access Denied" "Only the creator of this event can edit it.")}

      :else
      (let [location (when (and location-repo (:location-id event))
                       (lr/find-location-by-id location-repo (:location-id event)))
            values (event->form-values asset-url event location)]
        (render-event-form deps
                           http-status/ok
                           (edit-form-model deps user-id event values {}))))))

(defn update-event
  [{:keys [event-repo update-event-use-case asset-key location-repo group-repo asset-url link-for-route] :as deps} req]
  (let [event-id (safe-parse-uuid (get-in req [:path-params :id]))
        existing (when event-id (er/get-event event-repo event-id))
        user-id (get-in req [:session :user-id])]
    (cond
      (nil? existing)
      {:status http-status/not-found
       :body (error-page deps "Event Not Found" "The event you are looking for could not be found.")}

      (not= (:author-id existing) user-id)
      {:status http-status/forbidden
       :body (error-page deps "Access Denied" "Only the creator of this event can edit it.")}

      :else
      (let [params (get req :params)
            {:keys [parsed values]} (parse-event-params params)
            groups (user-group-options group-repo asset-url user-id (:group-id existing))
            errors (event-domain/validate-event parsed {:allowed-group-ids (set (map :uuid groups))})]
        (if (seq errors)
          (render-event-form deps
                             http-status/bad-request
                             (edit-form-model deps user-id existing values errors))
          (let [live? (= "live" (:type parsed))
                location (when live? (resolve-location location-repo params))
                event-attrs {:name (:name parsed)
                             :description (:description parsed)
                             :group-id (:group-id parsed)
                             :start-time (:start-time parsed)
                             :end-time (:end-time parsed)
                             :publish-at (:publish-at parsed)
                             :picture (when-let [u (:picture-url parsed)] (asset-key u))
                             :type (:type parsed)
                             :join-url (when-not live? (:join-url parsed))}
                [status _result uc-errors] (update-event-use-case {:event-id event-id
                                                                   :user-id user-id
                                                                   :event event-attrs
                                                                   :location location})]
            (cond
              (= :ok status)
              {:status http-status/see-other
               :headers {"Location" (link-for-route :events/by-id {:id event-id})}}

              (:forbidden uc-errors)
              {:status http-status/forbidden
               :body (error-page deps "Access Denied" "Only the creator of this event can edit it.")}

              :else
              {:status http-status/not-found
               :body (error-page deps "Event Not Found" "The event you are looking for could not be found.")})))))))

(defn add-event-links
  [deps event]
  (assoc event :event-link ((:link-for-route deps) :events/by-id {:id (:id event)})))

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

(defn- resolve-host
  [{:keys [group-repo user-repo asset-url link-for-route]} event]
  (let [group (when (and group-repo (:group-id event))
                (let [g (gr/find-group-by-id group-repo (:group-id event))]
                  (when (:id g) g)))]
    (if group
      {:kind :group
       :name (:name group)
       :avatar-url (resolve-group-avatar asset-url (:avatar group))
       :href (link-for-route :groups/by-id {:id (:id group)})}
      (let [author (when (and user-repo (:author-id event))
                     (ur/find-user-by-id user-repo (:author-id event)))]
        {:kind :user
         :name (or (not-empty (:name author)) default-user-name)
         :avatar-url (presentation-helpers/user-avatar-url asset-url (:avatar author))
         :href (if (:author-id event)
                 (link-for-route :users/by-id {:id (:author-id event)})
                 "/connect")}))))

(defn- resolve-view-location
  [location-repo event]
  (when (and (= "live" (:type event)) location-repo (:location-id event))
    (when-let [loc (lr/find-location-by-id location-repo (:location-id event))]
      (let [country (when (:country-code loc)
                      (let [c (lr/find-country-by-code location-repo (:country-code loc))]
                        (when (:code c) c)))]
        {:name (:name loc)
         :country-name (:name country)
         :latitude (:latitude loc)
         :longitude (:longitude loc)}))))

(defn- event-page
  [{:keys [event-repo location-repo clock link-for-route asset-url layout render] :as deps} req event error]
  (let [event-id (:id event)
        user-id (get-in req [:session :user-id])
        now (clock)
        creator? (and (some? user-id) (= (:author-id event) user-id))
        event-url (link-for-route :events/by-id {:id event-id})
        comments-url (link-for-route :comments {:entity-id event-id :entity-type "events"})
        location (resolve-view-location location-repo event)
        has-map? (and (number? (:latitude location)) (number? (:longitude location)))
        model {:event event
               :picture-url (resolve-picture-url asset-url (:picture event))
               :host (resolve-host deps event)
               :location location
               :scheduled? (event-domain/scheduled? event now)
               :creator? creator?
               :edit-href (when creator? (link-for-route :events/edit {:id event-id}))
               :back-href (or (link-for-route :connect) "/connect")
               :comment-action (d*-backend-action comments-url :get)
               :going-count (er/count-going event-repo event-id)
               :rsvp (when user-id (er/find-rsvp event-repo event-id user-id))
               :signed-in? (some? user-id)
               :ended? (event-domain/ended? event now)
               :rsvp-action (link-for-route :events/rsvp {:id event-id})
               :login-url (url-helpers/add-query-params "/login" {:return_to event-url})
               :error error}]
    (-> {:page-title (:name event)
         :content (presentation.show-event/present model)
         :head-tags (if has-map? event-map-head-tags [])}
        layout
        render)))

(defn- valid-companions
  [value]
  (when (or (string? value) (integer? value))
    (let [companions (->int value)]
      (when (and (integer? companions)
                 (<= 0 companions 9))
        companions))))

(defn- rsvp-event
  "Finds the Event in the request. Returns [:ok event] or the error response to send."
  [{:keys [event-repo clock] :as deps} req]
  (let [event-id (safe-parse-uuid (get-in req [:path-params :id]))
        event (when event-id (er/get-event event-repo event-id))
        user-id (get-in req [:session :user-id])
        now (clock)]
    (cond
      (or (nil? event) (not (event-domain/visible-to? event user-id now)))
      [:error {:status http-status/not-found
               :body (error-page deps "Event Not Found" "Event not found.")}]

      (event-domain/ended? event now)
      [:error {:status http-status/bad-request
               :body (event-page deps req event "This Event has ended.")}]

      :else [:ok event])))

(defn- rsvp-redirect
  [link-for-route event-id]
  {:status http-status/see-other
   :headers {"Location" (link-for-route :events/by-id {:id event-id})}})

(defn show-event
  [{:keys [event-repo clock] :as deps} req]
  (let [event-id (safe-parse-uuid (get-in req [:path-params :id]))
        event (when event-id (er/get-event event-repo event-id))
        user-id (get-in req [:session :user-id])
        now (clock)]
    (if (and event (event-domain/visible-to? event user-id now))
      {:status http-status/ok :body (event-page deps req event nil)}
      {:status http-status/not-found
       :body (error-page deps "Event Not Found" "Event not found.")})))

(defn set-rsvp
  [{:keys [event-repo link-for-route] :as deps} req]
  (let [user-id (get-in req [:session :user-id])
        [status result] (rsvp-event deps req)]
    (if (= :error status)
      result
      (let [event result
            companions (valid-companions (get-in req [:params :companions]))]
        (if (nil? companions)
          {:status http-status/bad-request
           :body (event-page deps req event "Companions must be a whole number from 0 to 9.")}
          (do
            (er/save-rsvp event-repo {:event-id (:id event)
                                      :user-id user-id
                                      :companions companions})
            (rsvp-redirect link-for-route (:id event))))))))

(defn cancel-rsvp
  [{:keys [event-repo link-for-route] :as deps} req]
  (let [user-id (get-in req [:session :user-id])
        [status result] (rsvp-event deps req)]
    (if (= :error status)
      result
      (do
        (er/cancel-rsvp event-repo (:id result) user-id)
        (rsvp-redirect link-for-route (:id result))))))
