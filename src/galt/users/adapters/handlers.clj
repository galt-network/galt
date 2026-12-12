(ns galt.users.adapters.handlers
  (:require
   [clojure.string :as str]
   [galt.connections.adapters.presentation :as connections-presentation]
   [galt.core.adapters.number-helpers :refer [->int]]
   [galt.core.adapters.presentation-helpers :as presentation-helpers]
   [galt.core.adapters.sse-helpers :refer [with-sse]]
   [galt.core.adapters.url-helpers :as url-helpers]
   [galt.core.infrastructure.web.helpers :refer [get-signals]]
   [galt.core.views.components.dropdown-search :refer [dropdown-search-menu
                                                       id-element-name
                                                       show-results-signal-name]]
   [galt.core.views.datastar-helpers :refer [js-literal]]
   [galt.groups.adapters.handlers :refer [head-tags-for-maps]]
   [galt.locations.adapters.picker :as location-picker]
   [galt.locations.domain.location-repository :as lr]
   [galt.users.adapters.presentation.connections :as presentation.connections]
   [galt.users.adapters.presentation.edit-profile :as presentation.edit-profile]
   [galt.users.adapters.presentation.profile :as presentation.profile]
   [galt.users.adapters.presentation.profile-completion :as presentation.profile-completion]
   [galt.users.adapters.presentation.users-list :as presentation.users-list]
   [galt.users.adapters.view-models :as view-models]
   [galt.users.domain.handle :as handle]
   [galt.users.domain.profile :as profile]
   [galt.users.domain.user-repository :as ur :refer [find-user-by-id]]
   [reitit.core]
   [starfederation.datastar.clojure.api :as d*]))

(defn show-users-list
  [{:keys [render search-users-use-case layout asset-url] :as deps} req]
  (let [active-tab (get-in req [:params :tab] "all")
        query (or (get-in req [:query-params "query"]) (get (get-signals req) :query))
        offset (->int (get (get-signals req) :offset 0))
        patch-mode (get-in req [:params :patch-mode])
        [_status result] (search-users-use-case {:query query :offset offset})
        next-offset (+ 10 offset)
        model (view-models/users-search-view-model (merge result
                                                           {:active-tab active-tab
                                                            :initial-signals (js-literal {:offset next-offset})
                                                            :link-for-route (:link-for-route deps)
                                                            :asset-url asset-url}))]
    (if (d*/datastar-request? req)
      (with-sse req
        (fn [send!]
          (send! :html (presentation.users-list/search-results model) {:selector "#search-results"
                                                                       :patch-mode patch-mode})
          (send! :signals {:offset next-offset})))
      {:status 200
       :body (-> {:content (presentation.users-list/present model)
                  :head-tags (when (= "nearby" active-tab) head-tags-for-maps)}
                 layout
                 render)})))

(def ^:private connections-limit 6)

(defn- profile-directory-url
  [deps owner-id]
  (url-helpers/route-url (:link-for-route deps) :users.connections/directory
                         {:id owner-id}
                         (str "/users/" owner-id "/connections")))

(defn- empty-people-result
  [query offset]
  {:people []
   :total 0
   :offset offset
   :limit connections-limit
   :next-offset offset
   :query query
   :common-only? false
   :exhausted? true})

(defn- empty-groups-result
  [query offset]
  {:groups []
   :total 0
   :offset offset
   :limit connections-limit
   :next-offset offset
   :query query
   :common-only? false
   :exhausted? true})

(defn- people-result
  [deps {:keys [profile-user-id viewer-id query offset common-only?]}]
  (let [[status result]
        (if-let [use-case (:list-people-use-case deps)]
          (use-case {:profile-user-id profile-user-id
                     :viewer-id viewer-id
                     :query query
                     :offset offset
                     :limit connections-limit
                     :common-only? common-only?})
          [:error nil nil])]
    (if (= :ok status)
      result
      (empty-people-result query offset))))

(defn- groups-result
  [deps {:keys [profile-user-id viewer-id query offset common-only?]}]
  (let [[status result]
        (if-let [use-case (:list-user-groups-use-case deps)]
          (use-case {:user-id profile-user-id
                     :viewer-id viewer-id
                     :query query
                     :offset offset
                     :limit connections-limit
                     :common-only? common-only?})
          [:error nil nil])]
    (if (= :ok status)
      result
      (empty-groups-result query offset))))

(defn- profile-connection
  [deps viewer-id owner-id]
  (when (and viewer-id
             (not= viewer-id owner-id)
             (:show-connection-use-case deps))
    (let [[status result] ((:show-connection-use-case deps)
                           {:viewer-id viewer-id
                            :profile-user-id owner-id})]
      (when (= :ok status)
        (:connection result)))))

(defn- incoming-requests-result
  [deps addressee-id]
  (when-let [use-case (:incoming-requests-use-case deps)]
    (let [[status result] (use-case {:addressee-id addressee-id
                                     :offset 0
                                     :limit 3})]
      (when (= :ok status)
        result))))

(defn- profile-page
  [{:keys [render layout show-profile-use-case] :as deps} req owner-id]
  (let [viewer-id (get-in req [:session :user-id])
        [status result] (show-profile-use-case {:user-id owner-id})]
    (if (= :ok status)
      (let [{:keys [user location]} result
            query (get-in req [:query-params "query"])
            active-tab (if (= "groups" (get-in req [:query-params "tab"]))
                         :groups
                         :people)
            directory-url (profile-directory-url deps owner-id)
            is-owner? (and (some? viewer-id) (= viewer-id owner-id))
            model (view-models/profile-page-view-model
                   {:user user
                    :location location
                    :viewer-id viewer-id
                    :connection (profile-connection deps viewer-id owner-id)
                    :active-tab active-tab
                    :people-result (people-result
                                    deps
                                    {:profile-user-id owner-id
                                     :viewer-id viewer-id
                                     :query query
                                     :offset 0
                                     :common-only? false})
                    :groups-result (groups-result
                                    deps
                                    {:profile-user-id owner-id
                                     :viewer-id viewer-id
                                     :query query
                                     :offset 0
                                     :common-only? false})
                    :requests-result (when is-owner?
                                       (incoming-requests-result deps owner-id))
                    :asset-url (:asset-url deps)
                    :link-for-route (:link-for-route deps)
                    :directory-url directory-url
                    :edit-href (url-helpers/route-url
                                (:link-for-route deps) :users.me/edit {} "/users/me/edit")
                    :create-group-url (when is-owner?
                                        (url-helpers/route-url
                                         (:link-for-route deps) :groups/new {} "/groups/new"))})]
        {:status 200
         :body (-> {:content (presentation.profile/present model)
                    :page-title (:name user)
                    :document-title (str (:name user) " — GALT")}
                   layout
                   render)})
      {:status 404
       :body (-> {:content (presentation.profile/present-error 404 "Profile not found")
                  :page-title "Profile not found"
                  :document-title "Profile not found — GALT"}
                 layout
                 render)})))

(defn show-my-profile
  [{:keys [render layout] :as deps} req]
  (profile-page deps req (get-in req [:session :user-id])))

(defn show-profile
  [{:keys [render layout] :as deps} req]
  (let [raw-id (get-in req [:path-params :id])
        owner-id (parse-uuid (str raw-id))]
    (if (nil? owner-id)
      {:status 400
       :body (-> {:content (presentation.profile/present-error 400 "Invalid profile address")
                  :page-title "Invalid profile address"
                  :document-title "Invalid profile address — GALT"}
                 layout
                 render)}
      (profile-page deps req owner-id))))

(defn- directory-signals
  [req]
  (when (d*/datastar-request? req)
    (try
      (get-signals req)
      (catch Exception _ nil))))

(defn- directory-signal
  [req & keys]
  (let [signals (or (directory-signals req) {})]
    (some (fn [k]
            (when (contains? signals k)
              (get signals k)))
          keys)))

(defn- ->long
  [value]
  (cond
    (number? value) (long value)
    (string? value) (parse-long value)
    :else nil))

(defn- directory-tab
  [req]
  (let [raw (or (directory-signal req :connectionsTab :connections-tab :tab)
                (get-in req [:query-params "tab"]))]
    (if (= "groups" (str raw))
      :groups
      :people)))

(defn- directory-query
  [req]
  (or (directory-signal req :connectionsQuery :connections-query :query)
      (get-in req [:query-params "query"])
      ""))

(defn- directory-common-only?
  [req]
  (let [value (or (directory-signal req :connectionsCommonOnly
                                    :connections-common-only :common-only)
                  (get-in req [:query-params "common-only"]))]
    (or (true? value) (= "true" value) (= "1" value))))

(defn- directory-patch-mode
  [req]
  (or (get-in req [:query-params "patch-mode"])
      (get-in req [:params :patch-mode])
      "inner"))

(defn- directory-offset
  [req active-tab]
  (or (->long (if (= :groups active-tab)
                (or (directory-signal req :connectionsGroupsOffset
                                      :connections-groups-offset)
                    (get-in req [:query-params "groups-offset"]))
                (or (directory-signal req :connectionsOffset :connections-offset)
                    (get-in req [:query-params "offset"]))))
      0))

(defn- directory-model
  [deps {:keys [owner-id viewer-id active-tab query common-only?
                people-offset groups-offset]}]
  (let [directory-url (profile-directory-url deps owner-id)]
    (view-models/connections-view-model
     {:owner-id owner-id
      :viewer-id viewer-id
      :active-tab active-tab
      :people-result (people-result deps {:profile-user-id owner-id
                                          :viewer-id viewer-id
                                          :query query
                                          :offset people-offset
                                          :common-only? common-only?})
      :groups-result (groups-result deps {:profile-user-id owner-id
                                          :viewer-id viewer-id
                                          :query query
                                          :offset groups-offset
                                          :common-only? common-only?})
      :asset-url (:asset-url deps)
      :link-for-route (:link-for-route deps)
      :directory-url directory-url})))

(defn- send-directory!
  [send! model patch-mode]
  (if (= "append" patch-mode)
    (if (= :groups (:active-tab model))
      (let [groups (:groups model)]
        (send! :html (map presentation.connections/group-card (:groups groups))
               {:selector "#connections-groups-grid" :patch-mode "append"})
        (send! :html (:summary groups)
               {:selector "#connections-groups-summary" :patch-mode "inner"})
        (send! :signals {:connectionsGroupsOffset (:next-offset groups)
                         :connectionsGroupsExhausted (:exhausted? groups)}))
      (let [people (:people model)]
        (send! :html (map connections-presentation/person-card (:people people))
               {:selector "#connections-people-grid" :patch-mode "append"})
        (send! :html (:summary people)
               {:selector "#connections-people-summary" :patch-mode "inner"})
        (send! :signals {:connectionsOffset (:next-offset people)
                         :connectionsExhausted (:exhausted? people)})))
    (do
      (send! :html (presentation.connections/tablist model)
             {:selector "#connections-tablist" :patch-mode "outer"})
      (send! :html (presentation.connections/panel model)
             {:selector "#connections-panel" :patch-mode "outer"})
      (when-let [switch (presentation.connections/common-switch model)]
        (send! :html switch
               {:selector "#common-connections-switch" :patch-mode "outer"}))
      (send! :signals {:connectionsOffset (:next-offset (:people model))
                       :connectionsExhausted (:exhausted? (:people model))
                       :connectionsGroupsOffset (:next-offset (:groups model))
                       :connectionsGroupsExhausted (:exhausted? (:groups model))
                       :connectionsCommonOnly (:common-only? model)
                       :connectionsTab (name (:active-tab model))}))))

(defn- directory-owner
  [req]
  (let [raw (get-in req [:path-params :id])]
    (cond
      (or (nil? raw) (= "me" (str raw)))
      (if-let [user-id (get-in req [:session :user-id])]
        {:owner-id user-id}
        {:error :unauthenticated})

      (uuid? raw) {:owner-id raw}
      (parse-uuid (str raw)) {:owner-id (parse-uuid (str raw))}
      :else {:error :bad-request})))

(defn- directory-failure
  [{:keys [status message]}]
  {:status status
   :headers {"content-type" "text/html; charset=utf-8"}
   :body (presentation.profile/present-error status message)})

(defn show-profile-connections
  "The Profile Connections directory endpoint. Datastar requests patch the tab
  counts, the active People/Groups panel, and (on a new page) the Common switch.
  Append requests add the next page to the active grid."
  [deps req]
  (let [{:keys [owner-id error]} (directory-owner req)]
    (cond
      error
      (if (= :bad-request error)
        (directory-failure {:status 400 :message "Invalid profile address"})
        (directory-failure {:status 401 :message "Sign in to view this Profile."}))

      (nil? ((or (:find-user-by-id deps) (constantly nil)) owner-id))
      (directory-failure {:status 404 :message "Profile not found"})

      :else
      (let [viewer-id (get-in req [:session :user-id])
            active-tab (directory-tab req)
            query (directory-query req)
            common-only? (directory-common-only? req)
            patch-mode (directory-patch-mode req)
            offset (directory-offset req active-tab)
            append? (= "append" patch-mode)
            model (directory-model deps
                                   {:owner-id owner-id
                                    :viewer-id viewer-id
                                    :active-tab active-tab
                                    :query query
                                    :common-only? common-only?
                                    :people-offset (if (and append?
                                                            (= :people active-tab))
                                                     offset
                                                     0)
                                    :groups-offset (if (and append?
                                                            (= :groups active-tab))
                                                     offset
                                                     0)})]
        (if (d*/datastar-request? req)
          (with-sse req
            (fn [send!]
              (send-directory! send! model patch-mode)))
          {:status 200
           :headers {"content-type" "text/html; charset=utf-8"}
           :body (presentation.connections/directory model)})))))

(defn- not-found
  [{:keys [render layout]}]
  {:status 404
   :body (-> {:content [:div {:class ["max-w-4xl" "mx-auto" "py-16" "text-center" "space-y-3"]}
                       [:h1 {:class ["font-headline" "text-headline-lg" "text-text-primary"]}
                        "Profile not found"]
                       [:p {:class ["font-body" "text-body-md" "text-on-surface-variant"]}
                        "This profile does not exist."]]
            :page-title "Profile not found"}
           layout
           render)})

(defn- editor-location-values
  [location]
  {:country-code (:country-code location)
   :city-id (str (:city-id location))
   :location-name (:name location)
   :latitude (str (:latitude location))
   :longitude (str (:longitude location))})

(defn- submitted-location-values
  [params]
  (select-keys params [:country-code :city-id :location-name :latitude :longitude]))

(def ^:private location-param-keys
  [:country-code :city-id :location-name :latitude :longitude])

(defn- location-values
  [params location]
  (if (some #(contains? params %) location-param-keys)
    (submitted-location-values params)
    (editor-location-values location)))

(defn- avatar-values
  [{:keys [asset-url asset-key]} user params]
  (let [submitted? (contains? params :uploaded-url)
        submitted (:uploaded-url params)
        key (if submitted? (asset-key submitted) (:avatar user))]
    {:key key
     :display (presentation-helpers/user-avatar-url asset-url key)
     :value (if submitted? (or submitted "") (or (some-> (:avatar user) asset-url) ""))}))

(defn- derived-handle
  [user-repo user]
  (let [base (handle/derive-handle (:name user))]
    (when (seq base)
      (handle/unique-handle
       base
       #(not (ur/handle-available? user-repo % (:id user)))))))

(defn- handle-value
  [user-repo user]
  (or (not-empty (:handle user))
      (derived-handle user-repo user)))

(defn- submitted
  [params key current]
  (if (contains? params key) (get params key) current))

(defn- edit-model
  [{:keys [user-repo location-repo] :as deps} req errors]
  (when-let [user (find-user-by-id user-repo (get-in req [:session :user-id]))]
    (let [params (:params req)
          location (lr/find-location-by-id location-repo (:location-id user))
          avatar (avatar-values deps user params)]
      {:user user
       :admin? (boolean (:admin user))
       :name (submitted params :user-name (:name user))
       :handle (if (contains? params :user-handle)
                 (:user-handle params)
                 (handle-value user-repo user))
       :description (submitted params :user-description (:description user))
       :avatar (:display avatar)
       :avatar-value (:value avatar)
       :countries (lr/all-countries location-repo)
       :location-values (location-values params location)
       :action-url (url-helpers/route-url (:link-for-route deps) :users/me
                                          {} "/users/me")
       :profile-url (url-helpers/route-url (:link-for-route deps) :users/me
                                           {} "/users/me")
       :errors errors})))

(defn edit-my-profile
  "The full Tailwind Profile editor at GET /users/me/edit."
  [{:keys [render layout] :as deps} req]
  (if-let [model (edit-model deps req nil)]
    {:status 200
     :body (-> {:content (presentation.edit-profile/present model)
                :head-tags (location-picker/head-tags)
                :page-title "Edit Profile"
                :document-title "Edit Profile — GALT"}
               layout
               render)}
    (not-found deps)))

(defn- handle-error-message
  [handle available?]
  (or (profile/handle-error handle)
      (when-not available? profile/handle-taken-error)
      ""))

(defn check-handle
  "Live, debounced case-insensitive Handle availability check for the signed-in
  User. Their own Handle stays available to them."
  [{:keys [user-repo]} req]
  (let [signals (get-signals req)
        handle (or (get signals :handle) (get-in req [:query-params "handle"]))
        user-id (get-in req [:session :user-id])
        format-error (profile/handle-error handle)
        available? (and (nil? format-error)
                        (ur/handle-available? user-repo
                                              (some-> handle str/trim)
                                              user-id))]
    (with-sse req
      (fn [send!]
        (send! :signals {:handle-error (handle-error-message handle available?)
                         :handle-available (boolean available?)})))))

(defn- completion-model
  [{:keys [user-repo asset-url link-for-route]} req values errors]
  (let [user (find-user-by-id user-repo (get-in req [:session :user-id]))
        return-to (or (url-helpers/safe-return-to (:return_to values))
                      (url-helpers/safe-return-to (get-in req [:query-params "return_to"])))
        submitted-name (:user-name values)
        submitted-description (:user-description values)
        uploaded-url (not-empty (:uploaded-url values))]
    {:name (or submitted-name (:name user) "")
     :avatar (or uploaded-url
                 (presentation-helpers/user-avatar-url asset-url (:avatar user)))
     :avatar-value (or uploaded-url (some-> (:avatar user) asset-url))
     :description (if (some? submitted-description)
                    submitted-description
                    (:description user))
     :errors errors
     :return-to return-to
     :skip-url (or return-to "/")
     :action (link-for-route :users.me/welcome)}))

(defn show-profile-completion
  "The lightweight first-login Profile Completion card."
  [{:keys [render layout] :as deps} req]
  {:status 200
   :body (-> {:content (presentation.profile-completion/present
                        (completion-model deps req {} nil))
              :auth? true
              :page-title "Profile Completion"
              :document-title "Profile Completion — GALT"}
             layout
             render)})

(defn update-profile-completion
  "Saves only avatar, Display Name and Short Bio, then continues to the safe
  `return_to`. An invalid Display Name re-renders the card with HTTP 422."
  [{:keys [complete-profile-use-case asset-key render layout] :as deps} req]
  (let [params (:params req)
        [status _result errors]
        (complete-profile-use-case
         {:user-id (get-in req [:session :user-id])
          :name (:user-name params)
          :avatar (asset-key (:uploaded-url params))
          :description (:user-description params)})]
    (if (= :ok status)
      {:status 303
       :headers {"Location" (or (url-helpers/safe-return-to (:return_to params))
                                (url-helpers/safe-return-to
                                 (get-in req [:query-params "return_to"]))
                                "/")}}
      {:status 422
       :body (-> {:content (presentation.profile-completion/present
                            (completion-model deps req params errors))
                  :auth? true
                  :page-title "Profile Completion"
                  :document-title "Profile Completion — GALT"}
                 layout
                 render)})))

(defn- profile-input
  [{:keys [asset-key]} params]
  (cond-> {:name (:user-name params)
           :handle (:user-handle params)}
    (contains? params :user-description) (assoc :description (:user-description params))
    (contains? params :uploaded-url) (assoc :avatar (asset-key (:uploaded-url params)))))

(defn update-my-profile
  "Saves the full Profile editor and redirects to the Profile on success. Invalid
  input re-renders the form with HTTP 422 and every submitted value preserved."
  [{:keys [render layout update-user-use-case link-for-route] :as deps} req]
  (if (edit-model deps req nil)
    (let [params (:params req)
          [status _result errors]
          (update-user-use-case
           {:user-id (get-in req [:session :user-id])
            :user (profile-input deps params)
            :location (submitted-location-values params)})]
      (if (= :ok status)
        {:status 303
         :headers {"Location" (or (link-for-route :users/me) "/users/me")}}
        (if-let [model (edit-model deps req errors)]
          {:status 422
           :body (-> {:content (presentation.edit-profile/present model)
                      :head-tags (location-picker/head-tags)
                      :page-title "Edit Profile"
                      :document-title "Edit Profile — GALT"}
                     layout
                     render)}
          (not-found deps))))
    (not-found deps)))

(defn search-users
  [{:keys [user-repo]} req]
  (let [signals (get-signals req)
        action (get-in req [:params :action])
        search-signal-name (get-in req [:params :search-signal-name])
        extra-signal-name (get-in req [:params :extra-signal-name])
        group-id (some-> (get signals (keyword extra-signal-name))
                         parse-uuid)
        query (get signals (keyword search-signal-name))
        fuzzy-find-users (fn [_q] (->> (ur/find-users-by-name user-repo query group-id)
                                      (map (fn [u] {:value (:name u) :id (:id u)}) ,,,)))]
    (with-sse req
      (fn [send!]
        (case action
          "search"
          (do
            (send! :html (dropdown-search-menu search-signal-name "/users/search" (fuzzy-find-users query)))
            (send! :signals {(show-results-signal-name search-signal-name) true}))
          "choose"
          (let [search-input-signal-name (get-in req [:params :name])
                search-input-signal-value (get-in req [:params :value])
                id-element-value (get-in req [:params :id])]
            (send! :signals {search-input-signal-name search-input-signal-value
                             (id-element-name search-input-signal-name) id-element-value
                             (show-results-signal-name search-input-signal-name) false})))))))
