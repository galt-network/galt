(ns galt.connect.domain.rank
  (:require
    [clojure.string :as str]))

(def ^:private match-order {:title 0 :title-fuzzy 1 :body 2})

(defn- activity-compare
  [a b]
  (compare (:activity-at b) (:activity-at a)))

(defn- relevance
  [hits query]
  (let [by-activity (sort activity-compare hits)]
    (if (str/blank? query)
      by-activity
      (sort-by #(get match-order (:match %) (count match-order)) by-activity))))

(defn- event?
  [hit]
  (= :event (:type hit)))

(defn- time-compare
  [a b]
  (cond
    (and (event? a) (event? b)) (compare (:start-time a) (:start-time b))
    (event? a) -1
    (event? b) 1
    :else (compare (:created-at b) (:created-at a))))

(defn- name-key
  [hit]
  (str/lower-case (str (:title hit))))

(defn- location-compare
  [a b]
  (let [la (:location-label a)
        lb (:location-label b)]
    (cond
      (and (str/blank? la) (str/blank? lb)) (compare (name-key a) (name-key b))
      (str/blank? la) 1
      (str/blank? lb) -1
      :else (let [by-label (compare (str/lower-case la) (str/lower-case lb))]
              (if (zero? by-label)
                (compare (name-key a) (name-key b))
                by-label)))))

(defn- size
  [hit]
  (or (case (:type hit)
        :group (:members hit)
        :event (:going hit)
        nil)
      0))

(defn- popularity-compare
  [a b]
  (cond
    (and (= :user (:type a)) (= :user (:type b)))
    (compare (:created-at b) (:created-at a))

    (= :user (:type a)) 1
    (= :user (:type b)) -1

    :else (let [by-size (compare (size b) (size a))]
            (if (zero? by-size)
              (activity-compare a b)
              by-size))))

(defn- ordered
  [compare-fn hits]
  (sort #(neg? (compare-fn %1 %2)) hits))

(defn sort-hits
  [hits {:keys [query sort]}]
  (case (or sort :relevance)
    :time (ordered time-compare hits)
    :location (ordered location-compare hits)
    :popularity (ordered popularity-compare hits)
    (relevance hits query)))
