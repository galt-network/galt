(ns galt.core.adapters.time-helpers
  (:require
    [clojure.string :as str]
    [galt.shared.translation :as translation]
    [java-time.api :as jt])
  (:import
    [java.time LocalDateTime ZoneId ZonedDateTime]
    [java.util Date]))

(defn relative-time
  ([^ZonedDateTime zdt] (relative-time zdt (jt/zoned-date-time) nil :en))
  ([^ZonedDateTime zdt ^ZonedDateTime now] (relative-time zdt now nil :en))
  ([^ZonedDateTime zdt ^ZonedDateTime now translator locale]
   (let [t (translation/translator-fn {:translator translator :locale locale})
         direction (fn [diff unit-key]
                     (let [abs-diff (Math/abs diff)
                           unit-str (t unit-key abs-diff)]
                       (cond
                         (> diff 0) (t :time/ago unit-str)
                         (< diff 0) (t :time/in unit-str)
                         :else (t :time/now))))
         years (jt/time-between zdt now :years)
         months (jt/time-between zdt now :months)
         weeks (jt/time-between zdt now :weeks)
         days (jt/time-between zdt now :days)
         hours (jt/time-between zdt now :hours)
         minutes (jt/time-between zdt now :minutes)
         seconds (jt/time-between zdt now :seconds)]
     (cond
       (not= 0 years) (direction years :time/year)
       (not= 0 months) (direction months :time/month)
       (not= 0 weeks) (direction weeks :time/week)
       (not= 0 days) (direction days :time/day)
       (not= 0 hours) (direction hours :time/hour)
       (not= 0 minutes) (direction minutes :time/minute)
       (not= 0 seconds) (direction seconds :time/second)
       :else (t :time/just-now)))))

(defn- ->local-date-time
  [value]
  (cond
    (instance? LocalDateTime value) value
    (instance? ZonedDateTime value) (.toLocalDateTime ^ZonedDateTime value)
    (instance? java.time.OffsetDateTime value) (.toLocalDateTime ^java.time.OffsetDateTime value)
    (instance? Date value)
    (LocalDateTime/ofInstant (.toInstant ^Date value) (ZoneId/systemDefault))
    :else nil))

(defn ->date
  [value]
  (cond
    (instance? Date value) value
    (instance? java.time.Instant value) (Date/from ^java.time.Instant value)
    (instance? ZonedDateTime value) (Date/from (.toInstant ^ZonedDateTime value))
    (instance? java.time.OffsetDateTime value) (Date/from (.toInstant ^java.time.OffsetDateTime value))
    (instance? LocalDateTime value) (Date/from (.toInstant (.atZone ^LocalDateTime value (ZoneId/systemDefault))))
    :else nil))

(defn relative-time-short
  "A compact relative timestamp for dense lists, such as `2d ago` or `in 3h`.
  Accepts the LocalDateTime values the database returns as well as zoned
  timestamps and java.util.Date. Defaults `now` to the current local time."
  ([value] (relative-time-short value (jt/local-date-time) nil :en))
  ([value now] (relative-time-short value now nil :en))
  ([value now translator locale]
   (let [t (translation/translator-fn {:translator translator :locale locale})
         value (->local-date-time value)
         now (->local-date-time now)]
     (when (and value now)
       (let [seconds (long (jt/time-between value now :seconds))
             abs-seconds (Math/abs seconds)
             minutes (quot abs-seconds 60)
             hours (quot abs-seconds 3600)
             days (quot abs-seconds 86400)
             weeks (quot days 7)
             months (quot days 30)
             years (quot days 365)
             [amount unit-key] (cond
                                 (< abs-seconds 60) [nil nil]
                                 (< abs-seconds 3600) [minutes :time/short-m]
                                 (< abs-seconds 86400) [hours :time/short-h]
                                 (< abs-seconds 604800) [days :time/short-d]
                                 (< abs-seconds 2592000) [weeks :time/short-w]
                                 (< abs-seconds 31536000) [months :time/short-mo]
                                 :else [years :time/short-y])]
         (cond
           (nil? unit-key) (t :time/now)
           (pos? seconds) (t :time/short-ago (t unit-key amount))
           :else (t :time/short-in (t unit-key amount))))))))

;; Formatting strings from https://docs.oracle.com/javase/8/docs/api/java/time/format/DateTimeFormatter.html
(defn short-format-with-time
  ([datetime]
   (str (jt/format :iso-local-date datetime) " " (jt/format "HH:mm" datetime)))
  ([datetime translator locale]
   (if-let [d (->date datetime)]
     (translation/format-date-time translator locale d)
     (short-format-with-time datetime))))

(defn short-format
  [datetime]
  (jt/format :iso-local-date datetime))

(defn num->ordinal-str [n]
  (let [last-digit (mod n 10)
        last-two-digits (mod n 100)]
    (str n
         (cond
           (or (= last-two-digits 11)
               (= last-two-digits 12)
               (= last-two-digits 13)) "th"
           (= last-digit 1) "st"
           (= last-digit 2) "nd"
           (= last-digit 3) "rd"
           :else "th"))))

(defn long-format
  [datetime]
  (let [day (jt/format "EEEE" datetime)
        {:keys [day-of-month]} (jt/as-map datetime)
        month-day (num->ordinal-str day-of-month)
        month (jt/format "LLLL" datetime)
        year (jt/format "uuuu" datetime)]
    (str day ", " (str/join " " [month-day "of" month year]))))

(defn long-format-with-time
  [datetime]
  (let [day (jt/format "EEE" datetime)
        {:keys [day-of-month]} (jt/as-map datetime)
        month-day (num->ordinal-str day-of-month)
        month (jt/format "LLL" datetime)
        year (jt/format "uu" datetime)
        time (jt/format "HH:mm" datetime)]
    (str time " on " day ", " (str/join " " [month-day "of" month "'" year]))))

(defn timestamp-id
  "Returns a string like 20250920133056 with 1/100 second precision
  Useful for generating somewhat unique ID-s"
  []
  (jt/format "yyyyMMddHHmmssSS" (jt/local-date-time)))

(defn parse-form-datetime
  [s]
  (when-not (str/blank? s)
    (jt/local-date-time s)))

(defn period-range
  "Returns a map with :start-time and :end-time as LocalDateTime for the given period keyword."
  ([kw] (period-range (jt/local-date-time) kw))

  ([now kw]
   {:pre [(keyword? kw) (jt/local-date-time? now)]}
   (let [today (jt/local-date now)
         midnight (jt/local-time 0 0)
         dow-value (.getValue (jt/day-of-week today))
         days-back (jt/days (dec dow-value))
         monday (jt/minus today days-back)
         saturday (jt/plus monday (jt/days 5))
         next-monday (jt/plus monday (jt/days 7))
         first-month (jt/adjust today :first-day-of-month)
         next-first-month (jt/adjust today :first-day-of-next-month)
         tomorrow (jt/plus today (jt/days 1))
         day-after (jt/plus today (jt/days 2))]
     (case kw
       :today [(jt/local-date-time today midnight) (jt/local-date-time tomorrow midnight)]
       :tomorrow [(jt/local-date-time tomorrow midnight) (jt/local-date-time day-after midnight)]
       :this-week [(jt/local-date-time monday midnight) (jt/local-date-time next-monday midnight)]
       :this-weekend [(jt/local-date-time saturday midnight) (jt/local-date-time next-monday midnight)]
       :next-week [(jt/local-date-time next-monday midnight)
                   (jt/local-date-time (jt/plus next-monday (jt/days 7)) midnight)]
       :this-month [(jt/local-date-time first-month midnight) (jt/local-date-time next-first-month midnight)]
       :this-year [(jt/local-date-time (jt/adjust today :first-day-of-year) midnight)
                   (jt/local-date-time (jt/adjust today :first-day-of-next-year) midnight)]
       :all []
       (throw (ex-info "Invalid period keyword" {:kw kw}))))))

(comment
  (require '[clojure.java-time.api :as jt])

  (def created-at (jt/zoned-date-time))
  (num->ordinal-str 42)
  (long-format created-at)
  (short-format created-at)
  (jt/java-date (jt/instant 1759002549000))
  (jt/instant 1759002549000)
  (jt/java-date 1759002549000)
  (jt/local-date-time)
  (jt/as-map (jt/zoned-date-time))
  (relative-time created-at created-at)
  (jt/format "yyyyMMddHHmmssSS" created-at)
  (jt/format "yyyyMMddHHmmssSS" (jt/local-date-time))
  (relative-time (jt/zoned-date-time 2025 1 1) (jt/zoned-date-time 2024 6 1))
  (period-range :today)
  (period-range :this-week)
  (jt/adjust (jt/local-date-time) :day-of-week)
  )
