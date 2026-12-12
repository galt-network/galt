(ns galt.groups.domain.use-cases.show-group
  (:require
    [galt.events.domain.event :as event]
    [galt.groups.domain.entities.group-membership :refer [allowed-action?]]))

(def group-events-limit
  "How many Group Events the view loads before visibility filtering."
  1000)

(defn- visible-group-events
  [viewing-user-id now events]
  (->> events
       (filter #(event/visible-to? % viewing-user-id now))
       (mapv #(assoc % :upcoming? (not (event/ended? % now))))))

(defn- by-start-time
  [events]
  (sort-by :start-time events))

(defn- reverse-start-time
  [a b]
  (compare (:start-time b) (:start-time a)))

(defn- ordered-events
  [events]
  (concat (by-start-time (filterv :upcoming? events))
          (sort-by :start-time reverse-start-time (remove :upcoming? events))))

(defn- with-locations
  [locations events]
  (let [by-id (into {} (map (juxt :id identity)) locations)]
    (mapv (fn [event]
            (if-let [location (get by-id (:location-id event))]
              (assoc event :location location)
              event))
          events)))

(defn show-group-use-case
  [{:keys [find-group-by-id find-location-by-id find-country-by-code
           find-membership-by-user list-members list-events locations-by-id
           find-join-request list-join-requests]}
   {:keys [group-id viewing-user-id now]}]
  (if-let [group (find-group-by-id group-id)]
    (let [membership (when viewing-user-id
                       (find-membership-by-user group-id viewing-user-id))]
      (if (and (:deleted-at group)
               (not (allowed-action? membership :reestablish)))
        [:error nil {:not-found true}]
        (let [location (when-let [location-id (:location-id group)]
                         (find-location-by-id location-id))
              country (when-let [country-code (:country-code location)]
                        (find-country-by-code country-code))
              join-request (when (and viewing-user-id (nil? membership))
                             (find-join-request group-id viewing-user-id))
              join-requests (if (allowed-action? membership :manage-join-requests)
                              (vec (list-join-requests group-id))
                              [])
              members (vec (list-members group-id))
              events (->> (list-events {:group-id group-id :limit group-events-limit})
                          (visible-group-events viewing-user-id now)
                          ordered-events
                          vec)
              locations (locations-by-id (keep :location-id events))]
          [:ok {:group group
                :location location
                :country country
                :membership membership
                :join-request join-request
                :join-requests join-requests
                :members members
                :events (with-locations locations events)
                :now now}
           nil])))
    [:error nil {:not-found true}]))
