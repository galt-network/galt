(ns galt.connections.adapters.memory-connection-repository
  (:require
   [clojure.string :as str]
   [galt.connections.domain.connection-repository :refer [ConnectionRepository]]))

(defn- pair-match?
  [user-id other-user-id connection]
  (let [pair #{user-id other-user-id}]
    (and (not= user-id other-user-id)
         (= pair #{(:requester-id connection) (:addressee-id connection)}))))

(defn- exact-match?
  [requester-id addressee-id connection]
  (and (= requester-id (:requester-id connection))
       (= addressee-id (:addressee-id connection))))

(defn- normalize-query
  [query]
  (some-> query str/trim not-empty (str/replace #"^@" "") str/trim not-empty))

(defn- matches-query?
  [query person]
  (or (nil? query)
      (let [haystack (str/lower-case (str (:name person) " " (:handle person)))]
        (str/includes? haystack (str/lower-case query)))))

(defn- other-id
  [user-id connection]
  (if (= user-id (:requester-id connection))
    (:addressee-id connection)
    (:requester-id connection)))

(defn- accepted-connections
  [connections user-id]
  (filter #(and (= :accepted (:status %))
                (or (= user-id (:requester-id %))
                    (= user-id (:addressee-id %))))
          connections))

(defn- mutual?
  [connections viewer-id person-id]
  (and viewer-id
       (not= viewer-id person-id)
       (some #(and (= :accepted (:status %))
                   (pair-match? viewer-id person-id %))
             connections)))

(defn- save-request!
  [connections clock requester-id addressee-id note]
  (let [result (atom nil)]
    (swap! connections
           (fn [rows]
             (if-let [existing (first (filter #(pair-match? requester-id addressee-id %) rows))]
               (if (and (= :pending (:status existing))
                        (= requester-id (:addressee-id existing))
                        (= addressee-id (:requester-id existing)))
                 (let [updated (assoc existing
                                      :status :accepted
                                      :updated-at (clock))]
                   (reset! result updated)
                   (mapv #(if (pair-match? requester-id addressee-id %) updated %) rows))
                 (do
                   (reset! result existing)
                   rows))
               (let [now (clock)
                     created {:requester-id requester-id
                              :addressee-id addressee-id
                              :status :pending
                              :note note
                              :created-at now
                              :updated-at now}]
                 (reset! result created)
                 (conj rows created)))))
    @result))

(defrecord MemoryConnectionRepository [connections users-by-id clock]
  ConnectionRepository

  (find-connection [_ user-id other-user-id]
    (first (filter #(pair-match? user-id other-user-id %) @connections)))

  (request-connection [_ requester-id addressee-id]
    (save-request! connections clock requester-id addressee-id nil))

  (request-connection [_ requester-id addressee-id note]
    (save-request! connections clock requester-id addressee-id note))

  (accept-connection [_ requester-id addressee-id]
    (let [result (atom nil)]
      (swap! connections
             (fn [rows]
               (if-let [pending (first (filter #(and (= :pending (:status %))
                                                     (exact-match? requester-id addressee-id %))
                                               rows))]
                 (let [accepted (assoc pending
                                       :status :accepted
                                       :updated-at (clock))]
                   (reset! result accepted)
                   (mapv #(if (exact-match? requester-id addressee-id %) accepted %) rows))
                 rows)))
      @result))

  (deny-connection [_ requester-id addressee-id]
    (let [result (atom nil)]
      (swap! connections
             (fn [rows]
               (if-let [pending (first (filter #(and (= :pending (:status %))
                                                     (exact-match? requester-id addressee-id %))
                                               rows))]
                 (do
                   (reset! result pending)
                   (vec (remove #(and (= :pending (:status %))
                                      (exact-match? requester-id addressee-id %))
                                rows)))
                 rows)))
      @result))

  (accept-all-incoming [_ addressee-id]
    (let [accepted (atom [])]
      (swap! connections
             (fn [rows]
               (mapv (fn [connection]
                       (if (and (= :pending (:status connection))
                                (= addressee-id (:addressee-id connection)))
                         (let [updated (assoc connection
                                              :status :accepted
                                              :updated-at (clock))]
                           (swap! accepted conj updated)
                           updated)
                         connection))
                     rows)))
      @accepted))

  (deny-all-incoming [_ addressee-id]
    (let [denied (atom [])]
      (swap! connections
             (fn [rows]
               (reduce (fn [kept connection]
                         (if (and (= :pending (:status connection))
                                  (= addressee-id (:addressee-id connection)))
                           (do (swap! denied conj connection) kept)
                           (conj kept connection)))
                       []
                       rows)))
      @denied))

  (list-people [_ {:keys [user-id viewer-id query offset limit common-only?]
                   :or {offset 0 limit 6}}]
    (let [query (normalize-query query)
          viewer-mutual? (and viewer-id (not= viewer-id user-id))
          people (->> (accepted-connections @connections user-id)
                      (map (fn [connection]
                             (let [person-id (other-id user-id connection)
                                   person (get users-by-id person-id {:id person-id})]
                               (assoc person
                                      :mutual? (boolean (and viewer-mutual?
                                                             (mutual? @connections viewer-id person-id)))))))
                      (filter #(matches-query? query %))
                      (filter #(or (not common-only?)
                                   (:mutual? %)))
                      (sort-by (juxt (comp str/lower-case #(or (:name %) "")) :id))
                      (drop offset)
                      (take limit))]
      (mapv #(select-keys % [:id :name :handle :avatar :mutual?]) people)))

  (count-people [_ {:keys [user-id viewer-id query common-only?]}]
    (let [query (normalize-query query)
          viewer-mutual? (and viewer-id (not= viewer-id user-id))]
      (count (->> (accepted-connections @connections user-id)
                  (map (fn [connection]
                         (let [person-id (other-id user-id connection)
                               person (get users-by-id person-id {:id person-id})]
                           (assoc person
                                  :mutual? (boolean (and viewer-mutual?
                                                         (mutual? @connections viewer-id person-id)))))))
                  (filter #(matches-query? query %))
                  (filter #(or (not common-only?)
                               (:mutual? %)))))))

  (list-incoming-requests [_ {:keys [addressee-id offset limit]
                              :or {offset 0 limit 6}}]
    (->> @connections
         (filter #(and (= :pending (:status %))
                       (= addressee-id (:addressee-id %))))
         (sort (fn [a b]
                 (let [by-time (compare (:created-at b) (:created-at a))]
                   (if (zero? by-time)
                     (compare (:requester-id a) (:requester-id b))
                     by-time))))
         (drop offset)
         (take limit)
         (map (fn [connection]
                (merge (get users-by-id (:requester-id connection)
                            {:id (:requester-id connection)})
                       {:requester-id (:requester-id connection)
                        :addressee-id (:addressee-id connection)
                        :status (:status connection)
                        :note (:note connection)
                        :created-at (:created-at connection)})))
         vec))

  (count-incoming-requests [_ addressee-id]
    (count (filter #(and (= :pending (:status %))
                         (= addressee-id (:addressee-id %)))
                   @connections))))

(defn new-memory-connection-repository
  ([]
   (new-memory-connection-repository nil))
  ([{:keys [users-by-id clock connections]}]
   (->MemoryConnectionRepository (atom (or connections []))
                                 (or users-by-id {})
                                 (or clock #(java.time.LocalDateTime/now)))))
