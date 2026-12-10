(ns galt.events.domain.event
  (:require
   [java-time.api :as jt]))

(defn ended?
  "An Event has ended when its end time, or its start time when it has no end
  time, is no longer in the future."
  [{:keys [start-time end-time]} now]
  (boolean
   (when-let [end (or end-time start-time)]
     (not (jt/before? now end)))))
