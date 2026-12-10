(ns galt.connect.domain.use-cases.search
  (:require
    [clojure.string :as str]
    [galt.connect.domain.rank :as rank]
    [galt.connect.domain.search-repository :as repo]
    [java-time.api :as jt]))

(defn- text-query
  [query]
  (when (seq (str/replace (str query) #"[^\p{L}\p{N}]" ""))
    query))

(defn- type-counts
  [hits]
  (merge {:user 0 :group 0 :event 0} (frequencies (map :type hits))))

(defn search
  [{:keys [search-repo clock]} {:keys [limit offset types] :or {limit 10 offset 0} :as command}]
  (let [command (-> command
                    (update :query text-query)
                    (assoc :now ((or clock jt/local-date-time)))
                    (dissoc :types))
        all (rank/sort-hits (repo/candidates search-repo command) command)
        selected (if (seq types)
                   (filter #(contains? types (:type %)) all)
                   all)]
    [:ok {:hits (->> selected (drop offset) (take limit) vec)
          :total (count selected)
          :counts (type-counts all)}]))

(defn location-labels
  [{:keys [search-repo clock]}]
  [:ok {:labels (repo/location-labels search-repo
                                      {:now ((or clock jt/local-date-time))})}
   nil])
