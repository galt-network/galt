(ns galt.events.domain.event
  (:require
   [clojure.string :as str]
   [java-time.api :as jt])
  (:import
   [java.net URI]))

(def valid-formats #{"live" "online"})

(defn ended?
  "An Event has ended when its end time, or its start time when it has no end
  time, is no longer in the future."
  [{:keys [start-time end-time]} now]
  (boolean
   (when-let [end (or end-time start-time)]
     (not (jt/before? now end)))))

(defn scheduled?
  "An Event is scheduled when its publish time is still in the future."
  [{:keys [publish-at]} now]
  (boolean
   (when publish-at
     (jt/after? publish-at now))))

(defn visible-to?
  "Hidden or scheduled Events are visible only to their creator."
  [{:keys [author-id hidden] :as event} user-id now]
  (or (and (some? user-id) (= author-id user-id))
      (and (not hidden)
           (not (scheduled? event now)))))

(defn valid-join-url?
  [url]
  (boolean
   (when-not (str/blank? url)
     (try
       (let [uri (URI. (str/trim url))]
         (and (contains? #{"http" "https"} (some-> (.getScheme uri) str/lower-case))
              (not (str/blank? (.getHost uri)))))
       (catch Exception _
         false)))))

(defn saveable-location?
  [{:keys [name latitude longitude]}]
  (and (not (str/blank? name))
       (number? latitude)
       (number? longitude)))

(defn validate-event
  [{:keys [name description type start-time end-time publish-at join-url group-id
           raw-start-time raw-end-time raw-publish-at raw-group-id]}
   {:keys [allowed-group-ids]}]
  (cond-> {}
    (str/blank? name)
    (assoc :name :events/err-name-required)

    (str/blank? description)
    (assoc :description :events/err-description-required)

    (not (contains? valid-formats type))
    (assoc :type :events/err-format-invalid)

    (and (nil? start-time) (str/blank? raw-start-time))
    (assoc :start-time :events/err-start-time-required)

    (and (nil? start-time) (not (str/blank? raw-start-time)))
    (assoc :start-time :events/err-start-time-invalid)

    (and (nil? end-time) (not (str/blank? raw-end-time)))
    (assoc :end-time :events/err-end-time-invalid)

    (and start-time end-time (not (jt/after? end-time start-time)))
    (assoc :end-time :events/err-end-before-start)

    (and (nil? publish-at) (not (str/blank? raw-publish-at)))
    (assoc :publish-at :events/err-publish-at-invalid)

    (and (= "online" type) (str/blank? join-url))
    (assoc :join-url :events/err-join-url-required)

    (and (= "online" type) (not (str/blank? join-url)) (not (valid-join-url? join-url)))
    (assoc :join-url :events/err-join-url-invalid)

    (and (nil? group-id) (not (str/blank? raw-group-id)))
    (assoc :group-id :events/err-group-invalid)

    (and group-id (not (contains? allowed-group-ids group-id)))
    (assoc :group-id :events/err-group-membership)))
