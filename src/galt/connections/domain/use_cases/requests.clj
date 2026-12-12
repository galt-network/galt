(ns galt.connections.domain.use-cases.requests)

(def ^:private default-limit 3)
(def ^:private max-limit 50)

(defn- bounded-limit
  [limit]
  (-> (or limit default-limit)
      (max 1)
      (min max-limit)))

(defn incoming-requests-use-case
  "A newest-first page of pending Connection requests addressed to `:addressee-id`.
  Only the addressee may read their queue; anonymous reads are rejected."
  [{:keys [list-incoming-requests count-incoming-requests]}
   {:keys [addressee-id offset limit]}]
  (if (nil? addressee-id)
    [:error nil {:error :unauthenticated}]
    (let [offset (max 0 (or offset 0))
          limit (bounded-limit limit)
          requests (vec (list-incoming-requests {:addressee-id addressee-id
                                                 :offset offset
                                                 :limit limit}))
          total (count-incoming-requests addressee-id)
          next-offset (+ offset (count requests))]
      [:ok {:requests requests
            :total total
            :offset offset
            :limit limit
            :next-offset next-offset
            :exhausted? (>= next-offset total)}
       nil])))
