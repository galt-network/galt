(ns galt.connect.domain.use-cases.search
  (:require
    [clojure.string :as str]
    [galt.connect.domain.rank :as rank]
    [galt.connect.domain.search-repository :as repo]
    [java-time.api :as jt]))

(defn- text-query
  [query]
  (let [query (-> (str query)
                  (str/replace #"^\s*@" "")
                  str/trim)]
    (when (seq (str/replace query #"[^\p{L}\p{N}]" ""))
      query)))

(defn- type-counts
  [hits]
  (merge {:user 0 :group 0 :event 0} (frequencies (map :type hits))))

(defn- matching
  [{:keys [search-repo clock]} {:keys [types] :as command}]
  (let [command (-> command
                    (update :query text-query)
                    (assoc :now ((or clock jt/local-date-time)))
                    (dissoc :types))
        all (vec (rank/sort-hits (repo/candidates search-repo command) command))
        selected (if (seq types)
                   (filterv #(contains? types (:type %)) all)
                   all)]
    {:all all :selected selected}))

(defn- located?
  [hit]
  (and (some? (:location-latitude hit))
       (some? (:location-longitude hit))))

(defn- globe-summary
  [hits]
  (let [located (filterv located? hits)]
    {:hits located
     :mapped (count located)
     :unmapped (- (count hits) (count located))}))

(defn search
  [deps {:keys [limit offset] :or {limit 10 offset 0} :as command}]
  (let [{:keys [all selected]} (matching deps command)]
    [:ok {:hits (->> selected (drop offset) (take limit) vec)
          :total (count selected)
          :counts (type-counts all)
          :globe (globe-summary selected)}]))

(defn location-labels
  [{:keys [search-repo clock]}]
  [:ok {:labels (repo/location-labels search-repo
                                      {:now ((or clock jt/local-date-time))})}
   nil])
