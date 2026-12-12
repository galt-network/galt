(ns galt.users.adapters.handlers
  (:require
   [clojure.string :as str]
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

(defn show-my-profile
  [{:keys [render layout show-profile-use-case asset-url link-for-route]} req]
  (let [user-id (get-in req [:session :user-id])
        [status result] (show-profile-use-case {:user-id user-id})
        edit-href (link-for-route :users.me/edit)]
    (case status
      :ok {:status 200
           :body (-> result
                     (update :user #(if % (update % :avatar asset-url) %))
                     (assoc :edit-href edit-href)
                     view-models/profile-view-model
                     presentation.profile/present
                     layout
                     render)}
      :error {:status 400
              :body (-> [result]
                        presentation.profile/present-error
                        layout
                        render)})))

(defn show-profile
  [{:keys [render layout show-profile-use-case asset-url]} req]
  (let [user-id (parse-uuid (get-in req [:path-params :id]))
        [status result] (show-profile-use-case {:user-id user-id})]
    (case status
      :ok {:status 200
           :body (-> result
                     (update :user #(if % (update % :avatar asset-url) %))
                     view-models/profile-view-model
                     presentation.profile/present
                     layout
                     render)}
      :error {:status 400
              :body (-> [result]
                        presentation.profile/present-error
                        layout
                        render)})))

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
   :city-id (:city-id location)
   :location-name (:name location)
   :latitude (:latitude location)
   :longitude (:longitude location)})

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
       :headers {"Location" (or (url-helpers/safe-return-to (:return_to params)) "/")}}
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
