(ns galt.learn.domain.use-cases.publish
  (:require
    [clojure.string :as str]
    [java-time.api :as jt]))

(defn state
  [lesson now]
  (let [at (:publish-at lesson)]
    (cond
      (nil? at) :draft
      (jt/after? at now) :scheduled
      :else :published)))

(defn state-label
  [state]
  (get {:draft "Draft" :scheduled "Scheduled" :published "Published"} state))

(defn- parse-at
  [date hour]
  (when-not (or (str/blank? date) (str/blank? hour))
    (try
      (jt/local-date-time (str date "T" hour))
      (catch Exception _ nil))))

(defn parse-timing
  "Returns [:ok publish-at] or [:error message]. :draft keeps nil."
  [{:keys [publish-timing publish-date publish-hour]} now]
  (let [timing (or publish-timing "draft")]
    (cond
      (= "draft" timing) [:ok nil]
      (= "immediate" timing) [:ok now]
      (= "scheduled" timing)
      (let [at (parse-at publish-date publish-hour)]
        (cond
          (nil? at) [:error "Pick a publish date and hour."]
          (not (jt/after? at now)) [:error "The publish date must be in the future."]
          :else [:ok at]))
      :else [:error "Pick a publish option."])))
