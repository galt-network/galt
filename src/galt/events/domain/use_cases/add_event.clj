(ns galt.events.domain.use-cases.add-event
  (:require
   [galt.events.domain.event :as event]))

(defn add-event-use-case
  [{:keys [add-event add-location]}
   {:keys [event location]}]
  (let [live? (= "live" (:type event))
        created-location (when (and live? (event/saveable-location? location))
                           (add-location location))
        event-to-save (-> event
                          (assoc :join-url (when-not live? (:join-url event)))
                          (cond->
                            created-location (assoc :location-id (:id created-location))
                            (not created-location) (dissoc :location-id)))]
    [:ok (add-event event-to-save) nil]))
