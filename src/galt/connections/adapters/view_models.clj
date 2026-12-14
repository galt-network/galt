(ns galt.connections.adapters.view-models
  (:require
   [clojure.string :as str]
   [galt.connections.domain.entities.connection :as connection]
   [galt.core.adapters.presentation-helpers :refer [user-avatar-url]]
   [galt.core.adapters.time-helpers :as th]
   [galt.core.adapters.url-helpers :refer [route-url]]
   [galt.shared.translation :as translation]))

(defn banner-view-model
  "The viewer-dependent Connect control for a Profile banner.
  `:state` is one of :anonymous, :self, :none, :pending-outgoing,
  :pending-incoming or :connected. URLs are absolute app paths."
  [{:keys [viewer-id profile-user-id connection link-for-route translator locale]}]
  (let [state (connection/state-for viewer-id profile-user-id connection)]
    {:state state
     :translator translator
     :locale locale
     :owner-id profile-user-id
     :connect-url (route-url link-for-route :users.connections/connect
                             {:id profile-user-id}
                             (str "/users/" profile-user-id "/connect"))
     :accept-url (route-url link-for-route :users.connections/accept
                            {:id profile-user-id}
                            (str "/users/" profile-user-id "/connection/accept"))}))

(defn- people-summary
  [t {:keys [total shown exhausted?]}]
  (cond
    (zero? (or total 0)) (t :connections/zero-connections)
    exhausted? (t :connections/showing-all total)
    :else (t :connections/showing-of shown total)))

(defn people-view-model
  "View data for the reusable People tab. `:result` is the People use case map
  with :people, :total, :offset, :limit, :next-offset, :query, :common-only?
  and :exhausted?."
  [{:keys [owner-id viewer-id result asset-url link-for-route translator locale]}]
  (let [t (translation/translator-fn translator locale)
        {:keys [people total offset limit next-offset query common-only? exhausted?]
         :or {offset 0 limit 6}} result
        shown (+ offset (count people))
        exhausted? (if (some? exhausted?)
                     exhausted?
                     (>= (+ offset limit) (or total 0)))
        people-url (route-url link-for-route :users.connections/people
                              {:id owner-id}
                              (str "/users/" owner-id "/connections/people"))
        show-common? (boolean (and viewer-id (not= viewer-id owner-id)))]
    {:owner-id owner-id
     :viewer-id viewer-id
     :translator translator
     :locale locale
     :people-url people-url
     :people (mapv (fn [person]
                     (assoc person
                            :translator translator
                            :locale locale
                            :href (route-url link-for-route :users/by-id
                                             {:id (:id person)}
                                             (str "/users/" (:id person)))
                            :avatar-url (user-avatar-url asset-url (:avatar person))
                            :handle-label (when-not (str/blank? (:handle person))
                                            (str "@" (:handle person)))
                            :mutual? (boolean (and (:mutual? person) show-common?))))
                   people)
     :total (or total 0)
     :shown shown
     :next-offset next-offset
     :query (or query "")
     :common-only? (boolean common-only?)
     :exhausted? exhausted?
     :empty? (zero? (or total 0))
     :show-common? show-common?
     :summary (people-summary t {:total total :shown shown :exhausted? exhausted?})}))

(defn- requests-summary
  [t {:keys [total shown exhausted?]}]
  (cond
    (zero? (or total 0)) (t :connections/showing-all 0)
    exhausted? (t :connections/showing-all total)
    :else (t :connections/showing-of shown total)))

(defn connection-requests-view-model
  "The own-Profile Connection requests queue. `:result` is the incoming
  requests use case map with :requests, :total, :offset, :limit, :next-offset
  and :exhausted?. The section is hidden on initial load when the queue is
  empty unless `:force-visible?` is set for an in-place empty-state patch."
  [{:keys [addressee-id result asset-url link-for-route force-visible? now translator locale]
    :or {now (java.time.LocalDateTime/now)}}]
  (let [t (translation/translator-fn translator locale)
        {:keys [requests total offset limit next-offset exhausted?]
         :or {offset 0 limit 3}} result
        shown (+ offset (count requests))
        exhausted? (if (some? exhausted?)
                     exhausted?
                     (>= (+ offset limit) (or total 0)))
        requests (mapv (fn [{:keys [id name handle avatar requester-id note created-at]}]
                         (let [requester-id (or requester-id id)]
                           {:id id
                            :translator translator
                            :locale locale
                            :requester-id requester-id
                            :name name
                            :handle-label (when-not (str/blank? handle)
                                            (str "@" handle))
                            :href (route-url link-for-route :users/by-id
                                             {:id id}
                                             (str "/users/" id))
                            :avatar-url (user-avatar-url asset-url avatar)
                            :note (when-not (str/blank? note) note)
                            :time-label (when-let [relative (th/relative-time-short created-at now translator locale)]
                                          (str "• " relative))
                            :accept-url (route-url
                                         link-for-route :users.connections/request-accept
                                         {:requester-id requester-id}
                                         (str "/users/me/connection-requests/"
                                              requester-id "/accept"))
                            :decline-url (route-url
                                          link-for-route :users.connections/request-decline
                                          {:requester-id requester-id}
                                          (str "/users/me/connection-requests/"
                                               requester-id "/decline"))}))
                       requests)
        request-rows requests]
    {:addressee-id addressee-id
     :translator translator
     :locale locale
     :visible? (boolean (or force-visible? (pos? (or total 0))))
     :total (or total 0)
     :shown shown
     :requests request-rows
     :requests-url (route-url link-for-route :users.connections/requests
                              {}
                              "/users/me/connection-requests")
     :accept-all-url (route-url link-for-route :users.connections/accept-all
                                {}
                                "/users/me/connection-requests/accept-all")
     :deny-all-url (route-url link-for-route :users.connections/deny-all
                              {}
                              "/users/me/connection-requests/deny-all")
     :next-offset next-offset
     :exhausted? exhausted?
     :empty? (zero? (or total 0))
     :summary (requests-summary t {:total total :shown shown :exhausted? exhausted?})}))
