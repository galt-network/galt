(ns galt.connect.adapters.memory-search-repository
  (:require
    [clj-fuzzy.metrics :as fuzzy]
    [clojure.string :as str]
    [galt.connect.domain.search-repository :as repo]
    [java-time.api :as jt]))

;; shortcut: this stand-in only strips a trailing s, Postgres stems with the
;; English configuration; keep fixture stems obviously equal, never read this
;; as stemmer parity.
(defn- stem
  [word]
  (str/replace word #"s$" ""))

(defn- words
  [text]
  (map stem (re-seq #"[a-z0-9]+" (str/lower-case (str text)))))

(def ^:private typo-min-length 5)
(def ^:private typo-max-distance 2)

;; shortcut: a length guard and a fixed edit distance stand in for pg_trgm's
;; word_similarity threshold; align both if a real corpus shows them disagreeing.
(defn- typo?
  [word line]
  (and (>= (count word) typo-min-length)
       (some #(<= (fuzzy/levenshtein word (str/lower-case %)) typo-max-distance)
             (str/split (str line) #"\s+"))))

(defn- searchable-words
  [hit]
  (into #{} (concat (words (:title hit))
                    (words (:handle hit))
                    (words (:description hit))
                    (words (:location-label hit)))))

(defn- title-text
  [hit]
  (str (:title hit) " " (:handle hit)))

(defn- matches-query?
  [hit query]
  (or (str/blank? query)
      (let [q (seq (words query))
            text (searchable-words hit)]
        (and q (every? #(or (text %) (typo? % (:title hit))) q)))))

(defn- in-text?
  [text q]
  (every? (into #{} (words text)) q))

(defn- fuzzy-in-text?
  [text q]
  (let [line-words (into #{} (words text))]
    (some #(or (line-words %) (typo? % text)) q)))

(defn- annotate
  [hit q]
  (assoc hit :match (cond (in-text? (title-text hit) q) :title
                          (fuzzy-in-text? (title-text hit) q) :title-fuzzy
                          :else :body)))

(def all-types #{:user :group :event})

(defn- ended?
  [hit now]
  (let [end (or (:end-time hit) (:start-time hit))]
    (or (nil? end) (not (jt/after? end now)))))

(defn- published?
  [hit now]
  (and (:publish-at hit) (not (jt/after? (:publish-at hit) now))))

(defn- listable?
  [hit now]
  (case (:type hit)
    :user (not (:deleted? hit))
    :event (and (not (:hidden? hit)) (published? hit now) (not (ended? hit now)))
    :group true
    false))

(defn- matches-format?
  [hit event-format]
  (or (nil? event-format)
      (= :all event-format)
      (not= :event (:type hit))
      (= (name event-format) (:format hit))))

(defn- matches-location-label?
  [hit location-label]
  (or (nil? location-label) (= location-label (:location-label hit))))

(defn new-memory-search-repository
  [hits]
  (reify repo/SearchRepository
    (candidates [_ {:keys [query types now event-format location-label]}]
      (let [wanted (if (seq types) types all-types)
            now (or now (jt/local-date-time))
            q (seq (words query))]
        (->> hits
             (filter #(listable? % now))
             (filter #(contains? wanted (:type %)))
             (filter #(matches-query? % query))
             (filter #(matches-format? % event-format))
             (filter #(matches-location-label? % location-label))
             (map #(if q (annotate % q) %)))))
    (location-labels [_ {:keys [now]}]
      (->> hits
           (filter #(listable? % (or now (jt/local-date-time))))
           (keep :location-label)
           (remove str/blank?)
           (remove #(= "Online" %))
           distinct
           (sort-by (juxt str/lower-case identity))
           vec))))
