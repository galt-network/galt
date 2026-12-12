(ns galt.connections.adapters.view-models
  (:require
   [clojure.string :as str]
   [galt.connections.domain.connection-repository :as repo]
   [galt.connections.domain.entities.connection :as connection]
   [galt.connections.domain.use-cases.people :as people-use-case]
   [galt.core.adapters.presentation-helpers :refer [user-avatar-url]]))

(defn- route-url
  [link-for-route route-name params fallback]
  (or (when link-for-route (link-for-route route-name params))
      fallback))

(defn banner-view-model
  "The viewer-dependent Connect control for a Profile banner.
  `:state` is one of :anonymous, :self, :none, :pending-outgoing,
  :pending-incoming or :connected. URLs are absolute app paths."
  [{:keys [viewer-id profile-user-id connection link-for-route]}]
  (let [state (connection/state-for viewer-id profile-user-id connection)]
    {:state state
     :owner-id profile-user-id
     :connect-url (route-url link-for-route :users.connections/connect
                             {:id profile-user-id}
                             (str "/users/" profile-user-id "/connect"))
     :accept-url (route-url link-for-route :users.connections/accept
                            {:id profile-user-id}
                            (str "/users/" profile-user-id "/connection/accept"))
     :deny-url (route-url link-for-route :users.connections/deny
                          {:id profile-user-id}
                          (str "/users/" profile-user-id "/connection/deny"))}))

(defn- people-summary
  [{:keys [total shown exhausted?]}]
  (cond
    (zero? (or total 0)) "0 connections"
    exhausted? (str "Showing all " total)
    :else (str "Showing " shown " of " total " — scroll for more")))

(defn people-view-model
  "View data for the reusable People tab. `:result` is the People use case map
  with :people, :total, :offset, :limit, :next-offset, :query, :common-only?
  and :exhausted?."
  [{:keys [owner-id viewer-id result asset-url link-for-route]}]
  (let [{:keys [people total offset limit next-offset query common-only? exhausted?]
         :or {offset 0 limit 6}} result
        shown (+ offset (count people))
        exhausted? (if (some? exhausted?)
                     exhausted?
                     (>= (+ offset limit) (or total 0)))
        people-url (route-url link-for-route :users.connections/people
                              {:id owner-id}
                              (str "/users/" owner-id "/connections/people"))]
    {:owner-id owner-id
     :viewer-id viewer-id
     :people-url people-url
     :people (mapv (fn [person]
                     (assoc person
                            :href (route-url link-for-route :users/by-id
                                             {:id (:id person)}
                                             (str "/users/" (:id person)))
                            :avatar-url (user-avatar-url asset-url (:avatar person))
                            :handle-label (when-not (str/blank? (:handle person))
                                            (str "@" (:handle person)))))
                   people)
     :total (or total 0)
     :shown shown
     :next-offset next-offset
     :query (or query "")
     :common-only? (boolean common-only?)
     :exhausted? exhausted?
     :empty? (zero? (or total 0))
     :show-common? (boolean (and viewer-id (not= viewer-id owner-id)))
     :summary (people-summary {:total total :shown shown :exhausted? exhausted?})
     :tab-label (str "People (" (or total 0) ")")}))

(defn profile-connections-view-model
  "Convenience model for mounting the Connection banner and People tab on a
  Profile View. Pass `{:connection-repo ...}` as deps and the Profile owner,
  optional viewer, paging/search options, plus `:asset-url` and
  `:link-for-route`."
  [{:keys [connection-repo]} {:keys [viewer-id profile-user-id query offset
                                     limit common-only? asset-url link-for-route]}]
  (let [connection (when (and viewer-id (not= viewer-id profile-user-id))
                     (repo/find-connection connection-repo viewer-id profile-user-id))
        [_ people-result] (people-use-case/people-use-case
                           {:list-people (partial repo/list-people connection-repo)
                            :count-people (partial repo/count-people connection-repo)}
                           {:profile-user-id profile-user-id
                            :viewer-id viewer-id
                            :query query
                            :offset offset
                            :limit limit
                            :common-only? common-only?})]
    {:banner (banner-view-model {:viewer-id viewer-id
                                 :profile-user-id profile-user-id
                                 :connection connection
                                 :link-for-route link-for-route})
     :people (people-view-model {:owner-id profile-user-id
                                 :viewer-id viewer-id
                                 :result people-result
                                 :asset-url asset-url
                                 :link-for-route link-for-route})}))
