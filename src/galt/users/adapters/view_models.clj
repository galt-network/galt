(ns galt.users.adapters.view-models
  (:require
   [clojure.string :as str]
   [galt.connections.adapters.view-models :as connection-view-models]
   [galt.core.adapters.presentation-helpers :refer [user-avatar-url]]
   [galt.core.adapters.url-helpers :refer [route-url]]
   [galt.groups.adapters.presentation :as group-presentation]
   [galt.shared.translation :as translation]))

(defn- connections-summary
  [t {:keys [total shown exhausted?]}]
  (cond
    (zero? (or total 0)) (t :connections/zero-connections)
    exhausted? (t :connections/showing-all total)
    :else (t :connections/showing-of shown total)))

(defn- group-role
  [t role]
  (case role
    :founder {:role-label (t :users/role-founder)
              :role-classes ["bg-primary-container" "border-border-gold"
                             "text-on-primary-container"]}
    :admin {:role-label (t :users/role-admin)
            :role-classes ["bg-surface-container-high" "border-border"
                           "text-secondary"]}
    {:role-label (t :users/role-member)
     :role-classes ["bg-surface-container-lowest" "border-border-subtle"
                    "text-on-surface-variant"]}))

(defn groups-tab-view-model
  "View data for the Profile Groups tab. `:result` is the User Groups use case
  map with :groups, :total, :offset, :limit, :next-offset, :query,
  :common-only? and :exhausted?."
  [{:keys [owner-id viewer-id result asset-url link-for-route directory-url
           translator locale]}]
  (let [t (translation/translator-fn translator locale)
        {:keys [groups total offset limit next-offset query common-only? exhausted?]
         :or {offset 0 limit 6}} result
        shown (+ offset (count groups))
        exhausted? (if (some? exhausted?)
                     exhausted?
                     (>= (+ offset limit) (or total 0)))
        show-common? (boolean (and viewer-id (not= viewer-id owner-id)))]
    {:owner-id owner-id
     :viewer-id viewer-id
     :translator translator
     :locale locale
     :groups-url directory-url
     :groups (mapv (fn [{:keys [id name avatar role members mutual?]}]
                     (merge {:id id
                             :name name
                             :href (route-url link-for-route :groups/by-id
                                              {:id id}
                                              (str "/groups/" id))
                             :avatar-url (group-presentation/group-avatar-url
                                          asset-url avatar)
                             :member-label (t :users/members-count members)
                             :mutual? (boolean (and mutual? show-common?))}
                            (group-role t role)))
                   groups)
     :total (or total 0)
     :shown shown
     :next-offset next-offset
     :query (or query "")
     :common-only? (boolean common-only?)
     :exhausted? exhausted?
     :empty? (zero? (or total 0))
     :show-common? show-common?
     :summary (connections-summary t {:total total :shown shown :exhausted? exhausted?})}))

(defn connections-view-model
  "The Profile Connections card data: People and Groups tabs, both counts and
  the shared directory URL used by search, paging and the Common switch."
  [{:keys [owner-id viewer-id active-tab people-result groups-result asset-url
           link-for-route directory-url translator locale]}]
  (let [people (assoc (connection-view-models/people-view-model
                       {:owner-id owner-id
                        :viewer-id viewer-id
                        :result people-result
                        :asset-url asset-url
                        :link-for-route link-for-route
                        :translator translator
                        :locale locale})
                      :people-url directory-url)
        groups (groups-tab-view-model {:owner-id owner-id
                                       :viewer-id viewer-id
                                       :result groups-result
                                       :asset-url asset-url
                                       :link-for-route link-for-route
                                       :directory-url directory-url
                                       :translator translator
                                       :locale locale})]
    {:active-tab (or active-tab :people)
     :translator translator
     :locale locale
     :show-common? (:show-common? people)
     :common-only? (:common-only? people)
     :directory-url directory-url
     :people people
     :groups groups}))

(defn- location-label
  [location]
  (when-not (str/blank? (:name location))
    (str (:name location)
         (when-not (str/blank? (:country-code location))
           (str " • " (:country-code location))))))

(defn profile-page-view-model
  "The whole Profile View model: Identity Banner, About description and the
  viewer-dependent Connections card."
  [{:keys [user location viewer-id connection active-tab people-result groups-result
           requests-result asset-url link-for-route edit-href create-group-url
           directory-url translator locale]}]
  (let [owner-id (:id user)
        directory-url (or directory-url (str "/users/" owner-id "/connections"))]
    {:translator translator
     :locale locale
     :user {:id owner-id
            :name (:name user)
            :handle-label (when-not (str/blank? (:handle user))
                            (str "@" (:handle user)))
            :avatar-url (user-avatar-url asset-url (:avatar user))
            :admin? (boolean (:admin user))}
     :location-label (location-label location)
     :is-owner? (and (some? viewer-id) (= viewer-id owner-id))
     :edit-href edit-href
     :banner (connection-view-models/banner-view-model
              {:viewer-id viewer-id
               :profile-user-id owner-id
               :connection connection
               :link-for-route link-for-route
               :translator translator
               :locale locale})
     :description (:description user)
     :connection-requests (when requests-result
                            (connection-view-models/connection-requests-view-model
                             {:addressee-id owner-id
                              :result requests-result
                              :asset-url asset-url
                              :link-for-route link-for-route}))
     :connections (assoc (connections-view-model
                          {:owner-id owner-id
                           :viewer-id viewer-id
                           :active-tab active-tab
                           :people-result people-result
                           :groups-result groups-result
                           :asset-url asset-url
                           :link-for-route link-for-route
                           :directory-url directory-url})
                         :create-group-url create-group-url)
     :create-group-url create-group-url}))
