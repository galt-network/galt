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
  "Returns [:ok publish-at nil] or [:error nil messages]. :draft keeps nil."
  [{:keys [publish-timing publish-date publish-hour]} now]
  (let [timing (or publish-timing "draft")]
    (cond
      (= "draft" timing) [:ok nil nil]
      (= "immediate" timing) [:ok now nil]
      (= "scheduled" timing)
      (let [at (parse-at publish-date publish-hour)]
        (cond
          (nil? at) [:error nil ["Pick a publish date and hour."]]
          (not (jt/after? at now)) [:error nil ["The publish date must be in the future."]]
          :else [:ok at nil]))
      :else [:error nil ["Pick a publish option."]])))

(defn publish-at-for
  "The publish-at a save should store. Without :publish-timing the form has no
  publish controls, so the current value is kept instead of unpublishing."
  [params existing-at now]
  (if (nil? (:publish-timing params))
    [:ok existing-at nil]
    (let [[status at errors] (parse-timing params now)]
      (if (and (= :ok status)
               (= "immediate" (:publish-timing params))
               existing-at
               (jt/before? existing-at now))
        [:ok existing-at nil]
        [status at errors]))))
