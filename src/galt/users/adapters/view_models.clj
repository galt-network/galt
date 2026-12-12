(ns galt.users.adapters.view-models
  (:require
   [clojure.string :as str]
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
                     (>= (+ offset limit) (or total 0)))]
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
                             :mutual? (boolean mutual?)}
                            (group-role role)))
                   groups)
     :total (or total 0)
     :shown shown
     :next-offset next-offset
     :query (or query "")
     :common-only? (boolean common-only?)
     :exhausted? exhausted?
     :empty? (zero? (or total 0))
     :show-common? (boolean (and viewer-id (not= viewer-id owner-id)))
     :summary (connections-summary {:total total :shown shown :exhausted? exhausted?})
     :tab-label (str "Groups (" (or total 0) ")")}))

(defn profile-view-model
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
