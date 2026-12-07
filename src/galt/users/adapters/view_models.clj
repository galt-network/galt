(ns galt.users.adapters.view-models
  (:require
   [galt.core.adapters.time-helpers :as th]
   [galt.core.adapters.url-helpers :refer [add-query-params]]))

(defn profile-view-model
  [{:keys [user groups location edit-href]}]
  {:edit-href edit-href
   :name (:name user)
   :description (:description user)
   :avatar (:avatar user)
   :slug (:slug user)
   :groups (map :name groups)
   :location-name (str (:name location) (when (:country-code location) (str ", " (:country-code location))))
   :latitude (:latitude location)
   :longitude (:longitude location)})

(defn login-result-view-model
  [status result]
  (let [name (-> result :user :name)
        message-classes {:ok :is-success
                         :error :is-danger}]
    {:name name
     :message-class (get message-classes status)
     :message-header (if (= :ok status) "Login successful!" "Login not successful")
     :message-body (case status
                     :error (:message result)
                     :ok (str "Welcome back, " name))}))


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
