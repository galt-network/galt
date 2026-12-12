(ns galt.groups.adapters.handlers
  (:require
    [clojure.string :as str]
    [galt.core.adapters.number-helpers :refer [->int]]
    [galt.core.adapters.presentation-helpers :as presentation-helpers]
    [galt.core.adapters.sse-helpers :refer [with-sse]] ; List-groups deps
   [galt.core.adapters.url-helpers :refer [add-query-params]]
   [galt.core.infrastructure.web.helpers :refer [get-signals]]
   [galt.core.views.datastar-helpers :refer [d*-backend-action]]
   [galt.groups.adapters.presentation :as group-presentation]
   [galt.groups.adapters.presentation.group-view :as presentation.group-view]
   [galt.groups.adapters.presentation.list-groups :as presentation.list-groups]
   [galt.groups.adapters.views :as views]
   [galt.groups.domain.entities.group-membership :as group-membership]
   [galt.locations.adapters.picker :as location-picker]
   [galt.locations.domain.location-repository :as lr]
   [ring.util.http-status :as http-status]
   [starfederation.datastar.clojure.api :as d*]))

(defn scittle-tag
  [file-name]
  [:script {:type "application/x-scittle" :src (str "/assets/scittle/" file-name)}])

(def head-tags-for-maps
  [[:link {:rel "stylesheet"
           :href "https://unpkg.com/leaflet@2.0.0-alpha.1/dist/leaflet.css"}]
   [:script {:src "https://unpkg.com/leaflet@2.0.0-alpha.1/dist/leaflet-global.js"}]
   (scittle-tag "geocoding-map.cljs")])

(defn new-group
  [{:keys [render layout location-repo content new-group-use-case link-for-route]} req]
  (let [countries (lr/all-countries location-repo) ; TODO move this to locations UI & handler
        model {:form {:action-name "Create"
                      :action-method :post
                      :action-target (link-for-route :groups)}
               :countries countries
               :group {}}
        [status result] (new-group-use-case {:user-id (get-in req [:session :user-id])})]
    (case status
      :ok {:status 200 :body (render (layout {:content (views/new-group model)
                                              :head-tags head-tags-for-maps}))}
      :error {:status 403 :body (-> (views/error-messages [result]) content layout render)})))

(defn- ->double
  [s]
  (when-not (str/blank? s) (parse-double s)))

(defn- location-params
  [params]
  (let [city-name (:location-name params)]
    {:latitude (->double (:latitude params))
     :longitude (->double (:longitude params))
     :name (if (str/blank? city-name) (:country-code params) city-name)
     :country-code (:country-code params)
     :city-id (->int (:city-id params))}))

; TODO add spec for deps (to have repo key with correct type)
(defn create-group
  [{:keys [render layout content add-group-use-case asset-key] :as deps} req]
  (let [params (get req :params)
        group-creation {:founder-id (get-in req [:session :user-id])
                        :name (:group-name params)
                        :avatar (asset-key (:uploaded-url params))
                        :description (:group-description params)
                        :location (location-params params)}
        [status group errors] (add-group-use-case group-creation)]
    (case status
      :ok {:status 303 :headers {"Location" ((:link-for-route deps) :groups/by-id {:id (:id group)})}}
      :error {:status 400
              :body (-> (views/error-messages errors)
                        content
                        layout
                        render)})))

(defn edit-group
  [{:keys [edit-group-use-case location-repo content render layout asset-url link-for-route]} req]
  (let [group-id (parse-uuid (get-in req [:path-params :id]))
        logged-in-user-id (get-in req [:session :user-id])
        [status result] (edit-group-use-case {:group-id group-id :editor-id logged-in-user-id})
        result (if result
                 (update result :avatar #(group-presentation/group-avatar-url asset-url %))
                 result)
        location (lr/find-location-by-id location-repo (:location-id result))
        delete-url (link-for-route :groups/by-id {:id group-id})
        model {:group result
               :location location
               :countries (lr/all-countries location-repo) ; TODO shouldn't pass this, refactor to locations
               :form
               {:action-name "Save"
                :action-method "PUT"
                :action-target (link-for-route :groups/by-id {:id group-id})
                :delete-action (d*-backend-action delete-url :delete)}}]
    (if (= status :ok)
      {:status 200 :body (render (layout {:content (views/edit-group model)
                                          :head-tags head-tags-for-maps}))}
      {:status 401 :body (render (layout (content (views/error-messages [(:message result)]))))})))

(defn update-group
  [{:keys [update-group-use-case link-for-route asset-key render layout content]} req]
  (let [params (get req :params)
        command {:editor-id (get-in req [:session :user-id])
                 :group {:id (parse-uuid (get-in req [:path-params :id]))
                         :name (:group-name params)
                         :description (:group-description params)
                         :avatar (asset-key (:uploaded-url params))}
                 :location (location-params params)}
        [status result] (update-group-use-case command)]
    (if (= :ok status)
      {:status 303 :headers {"Location" (link-for-route :groups/by-id {:id (:id result)})}}
      {:status 403 :body (-> (views/error-messages [(:message result)]) content layout render)})))

(defn delete-group
  [{:keys [delete-group-use-case]} req]
  (let [group-id (parse-uuid (get-in req [:path-params :id]))
        logged-in-user-id (get-in req [:session :user-id])]
    (delete-group-use-case {:deletor-id logged-in-user-id :group-id group-id})
    (with-sse req (fn [send!]
                    (send! :notification "Group successfully deleted")
                    (send! :js "window.location.href = 'https://dev.galt.is/groups'")))))

(defn add-group-links
  [deps group]
  (assoc group :group-link ((:link-for-route deps) :groups/by-id {:id (:id group)})))

(defn- group-rows
  [deps result]
  (->> (:groups result)
       (map (partial add-group-links deps) ,,,)
       (map (fn [g] (assoc g :location (get-in result [:locations (:id g)]))) ,,,)
       (map #(update % :avatar (:asset-url deps)) ,,,)))

(defn list-groups
  [{:keys [render list-groups-use-case layout] :as deps} req]
  (if (d*/datastar-request? req)
    (with-sse req
      (fn [send!]
        (let [signals (get-signals req)
              patch-mode (get-in req [:params :patch-mode])
              limit (if (= patch-mode "inner") 5 (get signals :limit 5))
              offset (if (= patch-mode "inner") 0 (get signals :offset 0))
              next-offset (+ limit offset)
              query-str (get signals :query "")
              command {:limit limit :offset offset :query query-str}
              [_status result] (list-groups-use-case command)
              model (group-rows deps result)]
          (send! :html (map presentation.list-groups/group-row model) {:selector "#group-rows"
                                                                       :patch-mode patch-mode})
          (send! :signals {:offset next-offset :limit limit}))))
    (let [limit 5
          offset 0
          [_status result] (list-groups-use-case {:query "" :limit limit :offset offset})
          model {:new-group-href ((:link-for-route deps) :groups/new)
                 :groups (group-rows deps result)
                 :location (:locations result)
                 :initial-signals "{offset: 5, limit: 5}"
                 :offset offset
                 :limit limit
                 }]
      {:status http-status/ok
       :body (-> model presentation.list-groups/present layout render)})))

(def ^:private default-event-picture
  "/assets/images/default-event-picture.png")

(defn- safe-parse-uuid
  [value]
  (cond
    (uuid? value) value
    (and (string? value) (not (str/blank? value)))
    (try
      (parse-uuid (str/trim value))
      (catch Exception _ nil))
    :else nil))

(defn- has-map?
  [{:keys [latitude longitude]}]
  (and (number? latitude) (number? longitude)))

(defn- handle-label
  [handle]
  (when-not (str/blank? handle)
    (str "@" handle)))

(defn- member-view
  [{:keys [asset-url link-for-route]} group-id viewer-membership member]
  (let [removable? (group-membership/allowed-action? viewer-membership
                                                     :remove-member
                                                     member)]
    {:id (:id member)
     :name (:name member)
     :handle-label (handle-label (:handle member))
     :avatar-url (presentation-helpers/user-avatar-url asset-url (:avatar member))
     :role (:role member)
     :removable? removable?
     :remove-action (when removable?
                      (link-for-route :groups/remove-member
                                      {:id group-id :user-id (:id member)}))
     :href (link-for-route :users/by-id {:id (:id member)})}))

(defn- join-request-view
  [{:keys [asset-url link-for-route]} group-id request]
  {:id (:id request)
   :name (:name request)
   :handle-label (handle-label (:handle request))
   :avatar-url (presentation-helpers/user-avatar-url asset-url (:avatar request))
   :href (link-for-route :users/by-id {:id (:id request)})
   :approve-action (link-for-route :groups/approve-join-request
                                   {:id group-id :user-id (:id request)})
   :decline-action (link-for-route :groups/decline-join-request
                                  {:id group-id :user-id (:id request)})})

(defn- event-picture-url
  [asset-url picture]
  (if (str/blank? picture)
    default-event-picture
    (or (when asset-url (asset-url picture)) picture default-event-picture)))

(defn- event-location-label
  [{:keys [type location]}]
  (if (= "online" type)
    "Online"
    (not-empty (:name location))))

(defn- event-view
  [{:keys [asset-url link-for-route]} event]
  {:id (:id event)
   :name (:name event)
   :start-time (:start-time event)
   :upcoming? (boolean (:upcoming? event))
   :picture-url (event-picture-url asset-url (:picture event))
   :location-label (event-location-label event)
   :href (link-for-route :events/by-id {:id (:id event)})})

(defn- event-counts
  [events]
  {:all (count events)
   :upcoming (count (filter :upcoming? events))
   :past (count (remove :upcoming? events))})

(defn- group-view-model
  [{:keys [asset-url link-for-route] :as deps}
   {:keys [group location country membership members events
           join-request join-requests]}
   signed-in?]
  (let [id (:id group)]
    {:group {:id id
             :name (:name group)
             :description (:description group)
             :avatar-url (group-presentation/group-avatar-url asset-url (:avatar group))
             :member-count (count members)}
     :location location
     :country-name (:name country)
     :has-map? (has-map? location)
     :viewer-role (:role membership)
     :signed-in? signed-in?
     :request-join? (and signed-in? (nil? membership))
     :join-request? (boolean join-request)
     :manage-join-requests? (group-membership/allowed-action?
                             membership :manage-join-requests)
     :can-leave? (group-membership/allowed-action? membership :leave)
     :edit-href (when (group-membership/allowed-action? membership :edit)
                  (link-for-route :groups/edit-group {:id id}))
     :login-href (add-query-params "/login"
                                   {:return_to (link-for-route :groups/by-id {:id id})})
     :request-join-href (link-for-route :groups/join-request {:id id})
     :cancel-join-request-href (link-for-route :groups/join-request {:id id})
     :leave-href (link-for-route :groups/leave {:id id})
     :join-requests (mapv #(join-request-view deps id %) join-requests)
     :members (mapv #(member-view deps id membership %) members)
     :events (mapv #(event-view deps %) events)
     :event-counts (event-counts events)
     :back-href (or (link-for-route :connect) "/connect")}))

(defn show-group
  [{:keys [layout render show-group-use-case clock] :as deps} req]
  (let [group-id (safe-parse-uuid (get-in req [:path-params :id]))
        [status result] (if group-id
                          (show-group-use-case
                           {:viewing-user-id (get-in req [:session :user-id])
                            :group-id group-id
                            :now (clock)})
                          [:error nil {:not-found true}])]
    (if (= :ok status)
      (let [model (group-view-model deps result
                                    (some? (get-in req [:session :user-id])))
            name (get-in result [:group :name])]
        {:status http-status/ok
         :body (-> {:page-title name
                    :document-title (str name " — GALT")
                    :content (presentation.group-view/present model)
                    :head-tags (when (has-map? (:location result))
                                 (location-picker/head-tags))}
                   layout
                   render)})
      {:status http-status/not-found
       :body (-> {:page-title "Group not found"
                  :document-title "Group not found — GALT"
                  :content (presentation.group-view/present-error 404 "Group not found")}
                 layout
                 render)})))

(defn- group-not-found
  [{:keys [layout render]}]
  (-> {:page-title "Group not found"
       :document-title "Group not found — GALT"
       :content (presentation.group-view/present-error http-status/not-found
                                                      "Group not found")}
      layout
      render))

(defn- group-action-error
  [{:keys [layout render]} status message]
  (let [title (cond
                (and (= status http-status/not-found)
                     (= message "Group not found")) "Group not found"
                (= status http-status/not-found) "Not found"
                (= status http-status/conflict) "Already a Member"
                :else "Action not allowed")]
    (-> {:page-title title
         :document-title (str title " — GALT")
         :content (presentation.group-view/present-error status message)}
        layout
        render)))

(defn- mutation-response
  [{:keys [link-for-route] :as deps} group-id [status _ errors]]
  (if (= :ok status)
    {:status http-status/see-other
     :headers {"Location" (link-for-route :groups/by-id {:id group-id})}}
    (let [status (cond
                   (:not-found errors) http-status/not-found
                   (:conflict errors) http-status/conflict
                   :else http-status/forbidden)
          message (or (:message errors)
                      (cond
                        (= status http-status/not-found) "Group not found"
                        (= status http-status/conflict) "This User is already a Member of the Group"
                        :else "You are not allowed to do that"))]
      {:status status
       :body (group-action-error deps status message)})))

(defn- run-group-action
  [deps req action]
  (if-let [group-id (safe-parse-uuid (get-in req [:path-params :id]))]
    (mutation-response deps group-id (action group-id))
    (group-not-found deps)))

(defn- run-target-action
  [deps req action]
  (let [group-id (safe-parse-uuid (get-in req [:path-params :id]))
        user-id (safe-parse-uuid (get-in req [:path-params :user-id]))]
    (cond
      (nil? group-id) (group-not-found deps)
      (nil? user-id) {:status http-status/not-found
                      :body (group-action-error deps
                                                http-status/not-found
                                                "This User is not a Group Member")}
      :else (mutation-response deps group-id (action group-id user-id)))))

(defn request-to-join
  [{:keys [request-join-use-case] :as deps} req]
  (run-group-action deps req
                    (fn [group-id]
                      (request-join-use-case
                       {:group-id group-id
                        :user-id (get-in req [:session :user-id])}))))

(defn cancel-join-request
  [{:keys [cancel-join-request-use-case] :as deps} req]
  (run-group-action deps req
                    (fn [group-id]
                      (cancel-join-request-use-case
                       {:group-id group-id
                        :user-id (get-in req [:session :user-id])}))))

(defn approve-join-request
  [{:keys [approve-join-request-use-case] :as deps} req]
  (run-target-action deps req
                     (fn [group-id user-id]
                       (approve-join-request-use-case
                        {:group-id group-id
                         :actor-id (get-in req [:session :user-id])
                         :user-id user-id}))))

(defn decline-join-request
  [{:keys [decline-join-request-use-case] :as deps} req]
  (run-target-action deps req
                     (fn [group-id user-id]
                       (decline-join-request-use-case
                        {:group-id group-id
                         :actor-id (get-in req [:session :user-id])
                         :user-id user-id}))))

(defn leave-group
  [{:keys [leave-group-use-case] :as deps} req]
  (run-group-action deps req
                    (fn [group-id]
                      (leave-group-use-case
                       {:group-id group-id
                        :user-id (get-in req [:session :user-id])}))))

(defn remove-member
  [{:keys [remove-member-use-case] :as deps} req]
  (run-target-action deps req
                     (fn [group-id user-id]
                       (remove-member-use-case
                        {:group-id group-id
                         :actor-id (get-in req [:session :user-id])
                         :user-id user-id}))))
