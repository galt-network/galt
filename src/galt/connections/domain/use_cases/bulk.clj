(ns galt.connections.domain.use-cases.bulk)

(defn accept-all-use-case
  [{:keys [accept-all-incoming]} {:keys [addressee-id]}]
  (if (nil? addressee-id)
    [:error nil {:error :unauthenticated}]
    (let [accepted (vec (accept-all-incoming addressee-id))]
      [:ok {:accepted accepted :count (count accepted)} nil])))

(defn deny-all-use-case
  [{:keys [deny-all-incoming]} {:keys [addressee-id]}]
  (if (nil? addressee-id)
    [:error nil {:error :unauthenticated}]
    (let [denied (vec (deny-all-incoming addressee-id))]
      [:ok {:denied denied :count (count denied)} nil])))
