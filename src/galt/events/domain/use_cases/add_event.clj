(ns galt.events.domain.use-cases.add-event
  (:require
   [clojure.string :as str]))

; TODO Checks that this user isn't spamming
;   < 10 events created within past hour
;   < 10 events created within past month
;   check against user settings (can override defaults)
(defn add-event-use-case
  [{:keys [add-event add-location]}
   {:keys [event location]}]
  (let [created-location (when (and (= "live" (:type event))
                                    (not (str/blank? (:name location))))
                           (add-location location))]
    [:ok (add-event (cond-> event
                      created-location (assoc :location-id (:id created-location))))]))
