(ns galt.events.domain.use-cases.update-event
  (:require
   [galt.events.domain.event :as event]))

(def ^:private editable-keys
  [:name :description :type :start-time :end-time :publish-at :group-id :picture :join-url])

(defn update-event-use-case
  [{:keys [get-event update-event add-location update-location]}
   {:keys [event-id user-id event location]}]
  (let [existing (get-event event-id)]
    (cond
      (nil? existing)
      [:error nil {:not-found "Event not found."}]

      (not= (:author-id existing) user-id)
      [:error nil {:forbidden "Only the creator can edit this event."}]

      :else
      (let [live? (= "live" (:type event))
            location-id (when (and live? (event/saveable-location? location))
                          (if-let [existing-loc-id (:location-id existing)]
                            (do (update-location existing-loc-id location)
                                existing-loc-id)
                            (:id (add-location location))))
            attrs (-> (select-keys event editable-keys)
                      (assoc :location-id location-id
                             :join-url (when-not live? (:join-url event))))]
        [:ok (or (update-event event-id attrs) (merge existing attrs)) nil]))))
