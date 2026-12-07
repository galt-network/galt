(ns galt.learn.domain.use-cases.catalog
  (:require [galt.learn.domain.topics :as topics]))

(def ^:private kinds [:lessons :modules :curricula])

(defn parse-view
  [raw]
  (if (contains? (set kinds) (keyword raw)) (keyword raw) :lessons))

(defn- with-ordinals
  [items]
  (map-indexed (fn [index item] (assoc item :ordinal (inc index))) items))

(defn- linked
  [items ids]
  (let [by-id (into {} (map (juxt :id identity)) items)]
    (with-ordinals (keep by-id ids))))

(defn published
  [lessons modules curricula]
  (let [module-cards (map-indexed
                      (fn [index module]
                        (let [published-lessons (linked lessons (:lesson-ids module))]
                          (assoc module
                                 :ordinal (inc index)
                                 :lessons published-lessons
                                 :lesson-count (count published-lessons))))
                      modules)]
    {:lessons (with-ordinals lessons)
     :modules module-cards
     :curricula (map-indexed
                 (fn [index curriculum]
                   (let [published-modules (linked module-cards (:module-ids curriculum))]
                     (assoc curriculum
                            :ordinal (inc index)
                            :modules published-modules
                            :lesson-count (count (set (mapcat (comp (partial map :id) :lessons) published-modules))))))
                 curricula)}))

(defn- matches?
  [topic item]
  (or (nil? topic)
      (some #{topic} (:topics item))))

(defn catalog
  [published {:keys [view topic]}]
  (let [view (parse-view view)
        topic (topics/normalize-name topic)
        topic (when (some #(matches? topic %) (view published)) topic)
        shown (fn [kind] (filter #(matches? topic %) (kind published)))]
    {:view view
     :topic topic
     :tabs (for [kind kinds]
             {:view kind
              :count (count (shown kind))
              :active? (= kind view)})
     :topics (sort (distinct (mapcat :topics (view published))))
     :items (shown view)}))

(defn lesson-context
  [lesson modules]
  (when-let [{:keys [lessons] :as module}
             (first (filter #((set (:lesson-ids %)) (:id lesson)) modules))]
    (let [position (count (take-while #(not= (:id lesson) (:id %)) lessons))
          next (nth lessons (inc position) nil)]
      {:module-title (:title module)
       :module-ordinal (:ordinal module)
       :lesson-ordinal (inc position)
       :next-lesson (when next (select-keys next [:title :slug]))})))
