(ns galt.users.adapters.view-models
  (:require
   [clojure.string :as str]
   [galt.connections.adapters.view-models :as connection-view-models]
   [galt.core.adapters.presentation-helpers :refer [user-avatar-url]]
   [galt.core.adapters.time-helpers :as th]
   [galt.core.adapters.url-helpers :refer [add-query-params]]))

(def default-group-avatar "/assets/images/avatar-128x128.png")

(defn- route-url
  [link-for-route route-name params fallback]
  (or (when link-for-route (link-for-route route-name params))
      fallback))

(defn- connections-summary
  [{:keys [total shown exhausted?]}]
  (cond
    (zero? (or total 0)) "0 connections"
    exhausted? (str "Showing all " total)
    :else (str "Showing " shown " of " total " — scroll for more")))

(defn- group-role
  [role]
  (case role
    :founder {:role-label "Founder"
              :role-classes ["bg-primary-container" "border-border-gold"
                             "text-on-primary-container"]}
    :admin {:role-label "Admin"
            :role-classes ["bg-surface-container-high" "border-border"
                           "text-secondary"]}
    {:role-label "Member"
     :role-classes ["bg-surface-container-lowest" "border-border-subtle"
                    "text-on-surface-variant"]}))

(defn groups-tab-view-model
  "View data for the Profile Groups tab. `:result` is the User Groups use case
  map with :groups, :total, :offset, :limit, :next-offset, :query,
  :common-only? and :exhausted?."
  [{:keys [owner-id viewer-id result asset-url link-for-route directory-url]}]
  (let [{:keys [groups total offset limit next-offset query common-only? exhausted?]
         :or {offset 0 limit 6}} result
        shown (+ offset (count groups))
        exhausted? (if (some? exhausted?)
                     exhausted?
                     (>= (+ offset limit) (or total 0)))
        show-common? (boolean (and viewer-id (not= viewer-id owner-id)))]
    {:owner-id owner-id
     :viewer-id viewer-id
     :groups-url directory-url
     :groups (mapv (fn [{:keys [id name avatar role members mutual?]}]
                     (merge {:id id
                             :name name
                             :href (route-url link-for-route :groups/by-id
                                              {:id id}
                                              (str "/groups/" id))
                             :avatar-url (if (str/blank? avatar)
                                           default-group-avatar
                                           (or (when asset-url (asset-url avatar))
                                               default-group-avatar))
                             :member-label (str members " "
                                                (if (= 1 members) "member" "members"))
                             :mutual? (boolean (and mutual? show-common?))}
                            (group-role role)))
                   groups)
     :total (or total 0)
     :shown shown
     :next-offset next-offset
     :query (or query "")
     :common-only? (boolean common-only?)
     :exhausted? exhausted?
     :empty? (zero? (or total 0))
     :show-common? show-common?
     :summary (connections-summary {:total total :shown shown :exhausted? exhausted?})
     :tab-label (str "Groups (" (or total 0) ")")}))

(defn connections-view-model
  "The Profile Connections card data: People and Groups tabs, both counts and
  the shared directory URL used by search, paging and the Common switch."
  [{:keys [owner-id viewer-id active-tab people-result groups-result asset-url
           link-for-route directory-url]}]
  (let [people (assoc (connection-view-models/people-view-model
                       {:owner-id owner-id
                        :viewer-id viewer-id
                        :result people-result
                        :asset-url asset-url
                        :link-for-route link-for-route})
                      :people-url directory-url)
        groups (groups-tab-view-model {:owner-id owner-id
                                       :viewer-id viewer-id
                                       :result groups-result
                                       :asset-url asset-url
                                       :link-for-route link-for-route
                                       :directory-url directory-url})]
    {:active-tab (or active-tab :people)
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
           asset-url link-for-route edit-href create-group-url directory-url]}]
  (let [owner-id (:id user)
        directory-url (or directory-url (str "/users/" owner-id "/connections"))]
    {:user {:id owner-id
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
               :link-for-route link-for-route})
     :description (:description user)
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

(defn profile-view-model
  "Deprecated profile shape kept for the legacy Users directory tests."
  [{:keys [user groups location edit-href]}]
  {:edit-href edit-href
   :name (:name user)
   :description (:description user)
   :avatar (:avatar user)
   :handle (:handle user)
   :groups (map :name groups)
   :location-name (str (:name location) (when (:country-code location) (str ", " (:country-code location))))
   :latitude (:latitude location)
   :longitude (:longitude location)})

; :tabs [{:name "All" :href (add-query-params (link-for-route :users/search))}]
(defn users-search-view-model
  [{:keys [users groups locations link-for-route active-tab initial-signals offset asset-url]}]
  (let [search-link (link-for-route :users)]
    {:active-tab (keyword active-tab)
     :offset offset
     :initial-signals initial-signals
     :tabs
     [{:name "All" :href (add-query-params search-link {:tab "all"}) :active? (= "all" active-tab)}
      {:name "Near you" :href (add-query-params search-link {:tab "nearby"}) :active? (= "nearby" active-tab)}]
     :locations locations
     :users
     (map
       (fn [u]
          {:name (:name u)
           :avatar (asset-url (:avatar u))
          :user-since (str (th/relative-time (:created-at u))
                           " ("
                           (th/short-format (:created-at u))
                           ")")
          :location (get locations (:location-id u))
          :groups (map (fn [g]
                         {:name (:name g)
                          :href (link-for-route :groups/by-id {:id (:id g)})})
                       (get groups (:id u)))
          :groups-count (count (get groups (:id u)))
          :link-to-profile (link-for-route :users/by-id {:id (:id u)})})
       users)}))
