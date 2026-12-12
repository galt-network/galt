(ns galt.users.adapters.handlers
  (:require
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
   [galt.locations.domain.location-repository :as lr]
   [galt.users.adapters.presentation.edit-profile :as presentation.edit-profile]
   [galt.users.adapters.presentation.profile :as presentation.profile]
   [galt.users.adapters.presentation.profile-completion :as presentation.profile-completion]
   [galt.users.adapters.presentation.users-list :as presentation.users-list]
   [galt.users.adapters.view-models :as view-models]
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

(def ^:private profile-head-tags
  (into [[:script {:src "https://cdn.jsdelivr.net/npm/scittle@0.8.32/dist/scittle.js"}]]
        head-tags-for-maps))

(defn edit-my-profile
  [{:keys [render location-repo user-repo layout asset-url link-for-route]} req]
  (let [logged-in-user-id (get-in req [:session :user-id])
        return-to (url-helpers/safe-return-to (get-in req [:query-params "return_to"]))
        user (some-> (find-user-by-id user-repo logged-in-user-id)
                     (update :avatar asset-url))
        location (lr/find-location-by-id location-repo (:location-id user))
        model {:user user
               :location location
               :countries (lr/all-countries location-repo) ; TODO shouldn't pass this, refactor to locations
               :return-to return-to
               :skip-url (or return-to (link-for-route :users/me))
               :form
               {:action-name "Save"
                :action-method "PUT"
                :action-target (link-for-route :users/me)}}]
    {:status 200
     :body (-> {:content (presentation.edit-profile/present model)
                :head-tags profile-head-tags
                :auth? true}
               layout
               render)}))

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

(defn- user-input-port
  [{:keys [asset-key]} req]
  (let [params (get req :params)
        user {:id (get-in req [:session :user-id])
              :name (:user-name params)
              :handle (:user-handle params)
              :avatar (asset-key (:uploaded-url params))
              :description (:user-description params)}
        location {:latitude (parse-double (:latitude params))
                  :longitude (parse-double (:longitude params))
                  :country-code (:country-code params)
                  :city-id (parse-long (:city-id params))
                  :name (:location-name params)}]
    {:user user :location location}))

(defn update-my-profile
  [{:keys [update-user-use-case render layout] :as deps} req]
  (let [user-params (user-input-port deps req)
        model (assoc user-params :form (get-in req [:params :form]))
        [status _result] (update-user-use-case user-params)]
    (if (= :ok status)
      {:status 303
       :headers {"Location" (or (url-helpers/safe-return-to (get-in req [:params :return_to]))
                                ((:link-for-route deps) :users/me))}}
      (-> model presentation.edit-profile/present layout render))))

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
