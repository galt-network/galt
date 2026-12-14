(ns galt.groups.adapters.handlers
  (:require
   [clojure.string :as str]
   [galt.core.adapters.presentation-helpers :as presentation-helpers]
   [galt.core.adapters.url-helpers :refer [add-query-params]]
   [galt.core.infrastructure.web.helpers :refer [safe-parse-uuid]]
   [galt.core.views.maps :as maps]
   [galt.groups.adapters.presentation :as group-presentation]
   [galt.groups.adapters.presentation.group-form :as presentation.group-form]
   [galt.groups.adapters.presentation.group-view :as presentation.group-view]
   [galt.groups.domain.entities.group :as group]
   [galt.groups.domain.entities.group-membership :as group-membership]
   [galt.groups.domain.group-repository :as gr]
   [galt.locations.domain.location-repository :as lr]
   [galt.locations.domain.resolve-location :as resolve-location]
   [galt.shared.translation :as translation]
   [ring.util.http-status :as http-status]))

(defn- sorted-countries
  [location-repo]
  (if location-repo
    (sort-by :name (lr/all-countries location-repo))
    []))

(defn- avatar-value
  [asset-url avatar]
  (when-not (str/blank? avatar)
    (or (when asset-url (asset-url avatar)) avatar)))

(defn- location-values
  [location]
  {:country-code (or (:country-code location) "")
   :city-id (if (:city-id location) (str (:city-id location)) "")
   :location-name (or (:name location) "")
   :latitude (if (number? (:latitude location)) (str (:latitude location)) "")
   :longitude (if (number? (:longitude location)) (str (:longitude location)) "")})

(defn- blank-form-values
  []
  (assoc (location-values nil)
         :name ""
         :description ""
         :avatar-value ""))

(defn- group-form-values
  [{:keys [asset-url]} group location]
  (assoc (location-values location)
         :name (or (:name group) "")
         :description (or (:description group) "")
         :avatar-value (avatar-value asset-url (:avatar group))))

(def ^:private location-param-keys
  [:country-code :city-id :location-name :latitude :longitude])

(defn- submitted-location-values
  [params fallback]
  (reduce (fn [values k]
            (if (contains? params k)
              (assoc values k (or (get params k) ""))
              values))
          fallback
          location-param-keys))

(defn- parse-group-params
  [params fallback-location]
  (let [uploaded (some-> (:uploaded-url params) str/trim)]
    {:values (assoc (submitted-location-values params fallback-location)
                    :name (or (:group-name params) "")
                    :description (or (:group-description params) "")
                    :avatar-value (or uploaded ""))
     :uploaded uploaded}))

(defn- error-field
  [message]
  (cond
    (= message group/name-length-error) :name
    (= message group/duplicate-name-error) :name
    (= message group/description-type-error) :description
    :else :form))

(defn- errors-by-field
  [messages]
  (reduce (fn [errors message]
            (update errors (error-field message) (fnil conj []) message))
          {}
          messages))

(def ^:private error-page-wrapper-classes
  ["max-w-xl" "mx-auto" "py-16" "text-center"])

(def ^:private error-card-classes
  ["p-8" "space-y-4" "bg-surface-container-low" "border-border" "rounded-xl"
   "border"])

(def ^:private error-title-classes
  ["font-headline" "text-headline-md" "text-text-primary"])

(def ^:private error-message-classes
  ["font-body" "text-body-md" "text-on-surface-variant"])

(def ^:private error-action-wrapper-classes
  ["pt-2"])

(def ^:private error-action-classes
  ["inline-flex" "items-center" "gap-2" "px-4" "py-2" "font-label"
   "text-label-sm" "uppercase" "tracking-wider" "bg-surface-container-high"
   "border-border" "text-text-primary" "rounded-lg" "border"
   "transition-colors" "hover:bg-surface-container-highest"])

(defn- error-page-content
  [{:keys [link-for-route translator]} locale title message]
  (let [t (translation/translator-fn translator locale)]
    [:div {:class error-page-wrapper-classes}
     [:div {:class error-card-classes}
      [:h1 {:class error-title-classes} title]
      [:p {:class error-message-classes} message]
      [:div {:class error-action-wrapper-classes}
       [:a {:href (or (when link-for-route (link-for-route :connect))
                      "/connect")
            :class error-action-classes}
        (t :groups/back-to-connect)]]]]))

(defn- error-page
  [{:keys [layout render] :as deps} req status title message]
  {:status status
   :body (-> {:page-title title
              :content (error-page-content deps (:locale req) title message)}
             (layout req)
             render)})

(defn- render-group-form
  [{:keys [layout render]} req status model]
  {:status status
   :body (-> {:page-title (:page-title model)
              :document-title (str (:page-title model) " — GALT")
              :content (presentation.group-form/present model)
              :head-tags (maps/leaflet-head-tags)}
             (layout req)
             render)})

(defn- create-form-model
  [{:keys [link-for-route location-repo asset-url translator]} locale values errors]
  (let [t (translation/translator-fn translator locale)]
    {:mode :create
     :page-title (t :groups/create-group)
     :back-href (or (when link-for-route (link-for-route :connect)) "/connect")
     :back-label (t :groups/back-to-connect)
     :action-url (or (when link-for-route (link-for-route :groups/new)) "/groups/new")
     :http-method "POST"
     :submit-label (t :groups/create-group)
     :values values
     :avatar-url (group-presentation/group-avatar-url asset-url (:avatar-value values))
     :countries (sorted-countries location-repo)
     :errors errors
     :translator translator
     :locale locale}))

(defn- edit-form-model
  [{:keys [link-for-route location-repo asset-url translator]} locale group membership values errors]
  (let [t (translation/translator-fn translator locale)
        group-url (or (when link-for-route
                        (link-for-route :groups/by-id {:id (:id group)}))
                      (str "/groups/" (:id group)))]
    {:mode :edit
     :page-title (t :groups/edit-group)
     :back-href group-url
     :back-label (t :groups/back-to-group)
     :action-url (or (when link-for-route
                       (link-for-route :groups/edit-group {:id (:id group)}))
                     (str group-url "/edit"))
     :delete-action-url (or (when link-for-route
                              (link-for-route :groups/delete-group {:id (:id group)}))
                            (str group-url "/delete"))
     :reestablish-action-url (or (when link-for-route
                                   (link-for-route :groups/reestablish-group {:id (:id group)}))
                                 (str group-url "/reestablish"))
     :http-method "PUT"
     :submit-label (t :groups/edit-group)
     :group-name (:name group)
     :deleted? (boolean (:deleted-at group))
     :founder? (group-membership/allowed-action? membership :reestablish)
     :values values
     :avatar-url (group-presentation/group-avatar-url asset-url (:avatar-value values))
     :countries (sorted-countries location-repo)
     :errors errors
     :translator translator
     :locale locale}))

(defn new-group
  [deps req]
  (render-group-form deps req http-status/ok
                     (create-form-model deps (:locale req) (blank-form-values) {})))

; TODO add spec for deps (to have repo key with correct type)
(defn create-group
  [{:keys [add-group-use-case asset-key location-repo] :as deps} req]
  (let [params (get req :params)
        {:keys [values uploaded]} (parse-group-params params (blank-form-values))
        group-creation {:founder-id (get-in req [:session :user-id])
                        :name (:name values)
                        :avatar (when-not (str/blank? uploaded) (asset-key uploaded))
                        :description (:description values)
                        :location (resolve-location/resolve-location location-repo params)}
        [status group errors] (add-group-use-case group-creation)]
    (if (= :ok status)
      {:status http-status/see-other
       :headers {"Location" ((:link-for-route deps) :groups/by-id {:id (:id group)})}}
      (render-group-form deps req http-status/unprocessable-entity
                         (create-form-model deps (:locale req) values (errors-by-field errors))))))

(defn edit-group
  [{:keys [edit-group-use-case group-repo location-repo translator] :as deps} req]
  (let [t (translation/translator-fn translator (:locale req))
        group-id (safe-parse-uuid (get-in req [:path-params :id]))
        editor-id (get-in req [:session :user-id])
        [status result errors] (edit-group-use-case {:group-id group-id
                                                     :editor-id editor-id})]
    (if (= :ok status)
      (let [location (when (:location-id result)
                       (lr/find-location-by-id location-repo (:location-id result)))
            membership (gr/find-membership-by-user group-repo group-id editor-id)
            values (group-form-values deps result location)]
        (render-group-form deps req http-status/ok
                           (edit-form-model deps (:locale req) result membership values {})))
      (if (:not-found errors)
        (error-page deps req http-status/not-found (t :groups/group-not-found) (t :groups/group-not-found-desc))
        (error-page deps req http-status/forbidden (t :groups/access-denied)
                    (t :groups/only-managers-edit))))))

(defn update-group
  [{:keys [group-repo update-group-use-case asset-key location-repo translator] :as deps} req]
  (let [t (translation/translator-fn translator (:locale req))
        group-id (safe-parse-uuid (get-in req [:path-params :id]))
        existing (when group-id (gr/find-group-by-id group-repo group-id))]
    (if (nil? (:id existing))
      (error-page deps req http-status/not-found (t :groups/group-not-found) (t :groups/group-not-found-desc))
      (let [params (get req :params)
            location (when (:location-id existing)
                       (lr/find-location-by-id location-repo (:location-id existing)))
            {:keys [values uploaded]} (parse-group-params params (location-values location))
            command {:editor-id (get-in req [:session :user-id])
                     :group {:id group-id
                             :name (:name values)
                             :description (:description values)
                             :avatar (when-not (str/blank? uploaded) (asset-key uploaded))}
                     :location (resolve-location/resolve-location location-repo params)}
            [status result errors] (update-group-use-case command)]
        (cond
          (= :ok status)
          {:status http-status/see-other
           :headers {"Location" ((:link-for-route deps) :groups/by-id
                                  {:id (or (:id result) group-id)})}}

          (:not-found errors)
          (error-page deps req http-status/not-found (t :groups/group-not-found) (t :groups/group-not-found-desc))

          (:forbidden errors)
          (error-page deps req http-status/forbidden (t :groups/access-denied)
                      (t :groups/only-managers-edit))

          :else
          (render-group-form deps req http-status/unprocessable-entity
                             (edit-form-model
                              deps (:locale req) existing
                              (gr/find-membership-by-user
                               group-repo group-id (get-in req [:session :user-id]))
                              values
                              (errors-by-field errors))))))))

(defn- group-action-error-page
  [{:keys [translator] :as deps} req errors]
  (let [t (translation/translator-fn translator (:locale req))]
    (if (:not-found errors)
      (error-page deps req http-status/not-found (t :groups/group-not-found) (t :groups/group-not-found-desc))
      (error-page deps req http-status/forbidden (t :groups/access-denied)
                  (t :groups/only-founder-delete)))))

(defn delete-group
  [{:keys [delete-group-use-case clock] :as deps} req]
  (let [group-id (safe-parse-uuid (get-in req [:path-params :id]))
        [status _ errors] (if group-id
                            (delete-group-use-case
                             {:deletor-id (get-in req [:session :user-id])
                              :group-id group-id
                              :now (clock)})
                            [:error nil {:not-found true}])]
    (if (= :ok status)
      {:status http-status/see-other
       :headers {"Location" (or ((:link-for-route deps) :connect) "/connect")}}
      (group-action-error-page deps req errors))))

(defn reestablish-group
  [{:keys [reestablish-group-use-case] :as deps} req]
  (let [group-id (safe-parse-uuid (get-in req [:path-params :id]))
        [status _ errors] (if group-id
                            (reestablish-group-use-case
                             {:actor-id (get-in req [:session :user-id])
                              :group-id group-id})
                            [:error nil {:not-found true}])]
    (if (= :ok status)
      {:status http-status/see-other
       :headers {"Location" ((:link-for-route deps) :groups/by-id {:id group-id})}}
      (group-action-error-page deps req errors))))
(def ^:private default-event-picture
  "/assets/images/default-event-picture.png")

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

(defn- invite-candidate-view
  [{:keys [asset-url link-for-route]} group-id candidate]
  {:id (:id candidate)
   :name (:name candidate)
   :handle-label (handle-label (:handle candidate))
   :avatar-url (presentation-helpers/user-avatar-url asset-url (:avatar candidate))
   :href (link-for-route :users/by-id {:id (:id candidate)})
   :invited? (boolean (:invited? candidate))
   :invite-action (link-for-route :groups/invite-user {:id group-id})})

(defn- event-picture-url
  [asset-url picture]
  (if (str/blank? picture)
    default-event-picture
    (or (when asset-url (asset-url picture)) picture default-event-picture)))

(defn- event-location-label
  [t {:keys [type location]}]
  (if (= "online" type)
    (t :groups/online)
    (not-empty (:name location))))

(defn- event-view
  [{:keys [asset-url link-for-route]} t event]
  {:id (:id event)
   :name (:name event)
   :start-time (:start-time event)
   :upcoming? (boolean (:upcoming? event))
   :picture-url (event-picture-url asset-url (:picture event))
   :location-label (event-location-label t event)
   :href (link-for-route :events/by-id {:id (:id event)})})

(defn- event-counts
  [events]
  {:all (count events)
   :upcoming (count (filter :upcoming? events))
   :past (count (remove :upcoming? events))})

(defn- group-view-model
  [{:keys [asset-url link-for-route translator] :as deps}
   locale
   {:keys [group location country membership members events
           invitation invite-query invite-candidates
           join-request join-requests]}
   signed-in?]
  (let [t (translation/translator-fn translator locale)
        id (:id group)]
    {:group {:id id
             :name (:name group)
             :description (:description group)
             :avatar-url (group-presentation/group-avatar-url asset-url (:avatar group))
             :member-count (count members)
             :deleted? (boolean (:deleted-at group))}
     :location location
     :country-name (:name country)
     :has-map? (has-map? location)
     :viewer-role (:role membership)
     :signed-in? signed-in?
     :request-join? (and signed-in? (nil? membership))
     :join-request? (boolean join-request)
     :invitation? (boolean invitation)
     :manage-join-requests? (group-membership/allowed-action?
                             membership :manage-join-requests)
     :manage-invitations? (group-membership/allowed-action? membership :invite)
     :can-leave? (group-membership/allowed-action? membership :leave)
     :edit-href (when (group-membership/allowed-action? membership :edit)
                  (link-for-route :groups/edit-group {:id id}))
     :group-href (link-for-route :groups/by-id {:id id})
     :login-href (add-query-params "/login"
                                   {:return_to (link-for-route :groups/by-id {:id id})})
     :request-join-href (link-for-route :groups/join-request {:id id})
     :leave-href (link-for-route :groups/leave {:id id})
     :accept-invitation-href (link-for-route :groups/accept-invitation {:id id})
     :decline-invitation-href (link-for-route :groups/decline-invitation {:id id})
     :invite-query (or invite-query "")
     :invite-candidates (mapv #(invite-candidate-view deps id %)
                              invite-candidates)
     :join-requests (mapv #(join-request-view deps id %) join-requests)
     :members (mapv #(member-view deps id membership %) members)
     :events (mapv #(event-view deps t %) events)
     :event-counts (event-counts events)
     :back-href (or (link-for-route :connect) "/connect")}))

(defn- group-not-found
  [{:keys [layout render translator]} req]
  (let [locale (:locale req)
        t (translation/translator-fn translator locale)
        title (t :groups/group-not-found)]
    {:status http-status/not-found
     :body (-> {:page-title title
                :document-title (str title " — GALT")
                :content (presentation.group-view/present-error http-status/not-found
                                                               title
                                                               translator
                                                               locale)}
               (layout req)
               render)}))

(defn show-group
  [{:keys [layout render show-group-use-case clock] :as deps} req]
  (let [locale (:locale req)
        group-id (safe-parse-uuid (get-in req [:path-params :id]))
        [status result] (if group-id
                          (show-group-use-case
                           {:viewing-user-id (get-in req [:session :user-id])
                            :group-id group-id
                            :invite-query (get-in req [:params :invite-query])
                            :now (clock)})
                          [:error nil {:not-found true}])]
    (if (= :ok status)
      (let [model (group-view-model deps locale result
                                    (some? (get-in req [:session :user-id])))
            name (get-in result [:group :name])]
        {:status http-status/ok
         :body (-> {:page-title name
                    :document-title (str name " — GALT")
                    :content (presentation.group-view/present model)
                    :head-tags (when (has-map? (:location result))
                                 (maps/leaflet-head-tags))}
                   (layout req)
                   render)})
      (group-not-found deps req))))

(defn- group-action-error
  [{:keys [layout render translator]} req status message]
  (let [locale (:locale req)
        t (translation/translator-fn translator locale)
        translated-msg (translation/translate-error translator locale message)
        title (cond
                (and (= status http-status/not-found)
                     (or (= message :groups/group-not-found)
                         (= message "Group not found"))) (t :groups/group-not-found)
                (= status http-status/not-found) (t :groups/not-found-title)
                (= status http-status/conflict) (t :groups/already-member-title)
                :else (t :groups/action-not-allowed))]
    (-> {:page-title title
         :document-title (str title " — GALT")
         :content (presentation.group-view/present-error status translated-msg translator locale)}
        (layout req)
        render)))

(defn- mutation-response
  [{:keys [link-for-route] :as deps} req group-id [status _ errors]]
  (if (= :ok status)
    {:status http-status/see-other
     :headers {"Location" (link-for-route :groups/by-id {:id group-id})}}
    (let [status (cond
                   (:not-found errors) http-status/not-found
                   (:conflict errors) http-status/conflict
                   :else http-status/forbidden)
          message (or (:message errors)
                      (cond
                        (= status http-status/not-found) :groups/group-not-found
                        (= status http-status/conflict) :groups/err-user-already-member
                        :else :groups/not-allowed-desc))]
      {:status status
       :body (group-action-error deps req status message)})))

(defn- run-group-action
  [deps req action]
  (if-let [group-id (safe-parse-uuid (get-in req [:path-params :id]))]
    (mutation-response deps req group-id (action group-id))
    (group-not-found deps req)))

(defn- run-target-action
  [deps req action]
  (let [group-id (safe-parse-uuid (get-in req [:path-params :id]))
        user-id (safe-parse-uuid (get-in req [:path-params :user-id]))]
    (cond
      (nil? group-id) (group-not-found deps req)
      (nil? user-id) {:status http-status/not-found
                      :body (group-action-error deps
                                                req
                                                http-status/not-found
                                                :groups/target-not-member-desc)}
      :else (mutation-response deps req group-id (action group-id user-id)))))

(defn request-to-join
  [{:keys [request-join-use-case] :as deps} req]
  (run-group-action deps req
                    (fn [group-id]
                      (request-join-use-case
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

(defn invite-user
  [{:keys [invite-user-use-case] :as deps} req]
  (let [group-id (safe-parse-uuid (get-in req [:path-params :id]))
        user-id (safe-parse-uuid (get-in req [:params :user-id]))
        query (get-in req [:params :invite-query])]
    (cond
      (nil? group-id)
      (group-not-found deps req)

      (nil? user-id)
      {:status http-status/not-found
       :body (group-action-error deps req http-status/not-found :groups/err-user-not-found)}

      :else
      (let [response (mutation-response
                      deps req group-id
                      (invite-user-use-case
                       {:group-id group-id
                        :actor-id (get-in req [:session :user-id])
                        :user-id user-id}))]
        (if (and (= http-status/see-other (:status response))
                 (not (str/blank? query)))
          (update-in response [:headers "Location"] add-query-params
                     {:invite-query query})
          response)))))

(defn accept-invitation
  [{:keys [accept-invitation-use-case] :as deps} req]
  (run-group-action deps req
                    (fn [group-id]
                      (accept-invitation-use-case
                       {:group-id group-id
                        :user-id (get-in req [:session :user-id])}))))

(defn decline-invitation
  [{:keys [decline-invitation-use-case] :as deps} req]
  (run-group-action deps req
                    (fn [group-id]
                      (decline-invitation-use-case
                       {:group-id group-id
                        :user-id (get-in req [:session :user-id])}))))
