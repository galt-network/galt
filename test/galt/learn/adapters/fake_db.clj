(ns galt.learn.adapters.fake-db
  (:require [clojure.string :as str]
            [galt.core.adapters.db-access :as db])
  (:import (java.time LocalDateTime)))

(def ^:private item-tables
  #{:learn_lessons :learn_modules :learn_curricula})

(def ^:private link-tables
  {:learn_lesson_topics {:parent :lesson_id}
   :learn_module_topics {:parent :module_id}
   :learn_curriculum_topics {:parent :curriculum_id}
   :learn_module_lessons {:parent :module_id}
   :learn_curriculum_modules {:parent :curriculum_id}})

(defn- initial-state
  []
  {:learn_lessons {}
   :learn_modules {}
   :learn_curricula {}
   :learn_topics {}
   :learn_lesson_topics #{}
   :learn_module_topics #{}
   :learn_curriculum_topics #{}
   :learn_module_lessons #{}
   :learn_curriculum_modules #{}
   :next-topic-id 1
   :tx-depth 0
   :writes []})

(defn- select-returning
  [returning rows]
  (if (or (nil? returning) (= [:*] returning))
    rows
    (mapv #(select-keys % returning) rows)))

(defn- insert-item!
  [state table rows returning]
  (let [rows (mapv (fn [row]
                     (cond-> (assoc row :id (or (:id row) (random-uuid)))
                       (nil? (:created_at row)) (assoc :created_at (LocalDateTime/now))))
                   rows)]
    (swap! state update table merge (into {} (map (juxt :id identity)) rows))
    (select-returning returning rows)))

(defn- insert-topic!
  [state rows returning do-nothing?]
  (let [result (mapv (fn [{:keys [name]}]
                       (if-let [[id _] (first (filter (fn [[_ row]] (= name (:name row)))
                                                      (:learn_topics @state)))]
                         (when-not do-nothing? {:id id})
                         (let [id (:next-topic-id @state)]
                           (swap! state (fn [s]
                                          (-> s
                                              (assoc-in [:learn_topics id] {:id id :name name})
                                              (update :next-topic-id inc))))
                           {:id id})))
                     rows)]
    (select-returning returning (remove nil? result))))

(defn- insert-link!
  [state table rows]
  (swap! state update table into rows)
  [])

(defn- insert!
  [state q]
  (let [table (first (:insert-into q))
        rows (:values q)
        returning (:returning q)]
    (cond
      (contains? item-tables table) (insert-item! state table rows returning)
      (= :learn_topics table) (insert-topic! state rows returning (:do-nothing q))
      (contains? link-tables table) (insert-link! state table rows)
      :else [])))

(defn- delete!
  [state q]
  (let [table (first (:delete-from q))
        id (nth (:where q) 2)]
    (cond
      (contains? link-tables table)
      (let [parent (:parent (link-tables table))]
        (swap! state update table
               (fn [rows] (into #{} (remove #(= id (get % parent))) rows))))

      (contains? item-tables table)
      (do
        (swap! state update table dissoc id)
        (doseq [[link-table {:keys [parent]}] link-tables]
          (swap! state update link-table
                 (fn [rows] (into #{} (remove #(= id (get % parent))) rows))))))
    []))

(defn- update!
  [state q]
  (let [table (first (:update q))
        id (nth (:where q) 2)
        row (merge (get-in @state [table id]) (:set q))]
    (swap! state assoc-in [table id] row)
    (if (:returning q) [row] [])))

(defn- eval-expr
  [row expr]
  (cond
    (keyword? expr) (get row expr)
    (vector? expr) (let [[op & args] expr
                         args (map #(eval-expr row %) args)]
                     (case op
                       :strpos (if (str/includes? (str (first args)) (str (second args))) 1 0)
                       (throw (ex-info (str "Unsupported expression: " expr) {:expr expr}))))
    :else expr))

(defn- eval-where
  [row expr]
  (if (nil? expr)
    true
    (let [[op & args] expr]
      (case op
        :and (every? #(eval-where row %) args)
        :or (some #(eval-where row %) args)
        := (= (eval-expr row (first args)) (eval-expr row (second args)))
        :> (> (eval-expr row (first args)) (eval-expr row (second args)))
        :in (contains? (set (second args)) (eval-expr row (first args)))
        :not-in (not (contains? (set (second args)) (eval-expr row (first args))))
        true))))

(defn- project
  [row select]
  (if (or (nil? select) (= [:*] select))
    row
    (into {}
          (map (fn [entry]
                 (if (vector? entry)
                   (let [[expr alias] entry]
                     [alias (get row (if (contains? row alias) alias expr))])
                   [entry (get row entry)])))
          select)))

(defn- apply-limit
  [q rows]
  (->> rows
       (drop (or (:offset q) 0))
       (take (or (:limit q) Integer/MAX_VALUE))))

(defn- topic-link-rows
  [state table]
  (let [topics (:learn_topics @state)]
    (for [row (get @state table)
          :let [topic (get topics (:topic_id row))]
          :when topic]
      (assoc row :topic_name (:name topic)))))

(defn- join-topic-table?
  [q]
  (some #(= :learn_topics (first %)) (:join q)))

(defn- from-table
  [from]
  (cond
    (keyword? from) from
    (keyword? (first from)) (first from)
    (vector? (first from)) (first (first from))))

(defn- select!
  [state q]
  (let [from (:from q)
        select (:select q)
        table (from-table from)]
    (cond
      (= [[[:count :*] :count]] select)
      (let [rows (if (contains? link-tables table)
                   (get @state table)
                   (vals (get @state table)))]
        [{:count (count rows)}])

      (join-topic-table? q)
      (->> (topic-link-rows state table)
           (filter #(eval-where % (:where q)))
           (map #(project % select))
           (apply-limit q))

      (some? table)
      (let [rows (if (contains? link-tables table)
                   (seq (get @state table))
                   (vals (get @state table)))]
        (->> rows
             (filter #(eval-where % (:where q)))
             (map #(project % select))
             (apply-limit q)))

      :else [])))

(defn- run
  [state q]
  (when (or (:insert-into q) (:update q) (:delete-from q))
    (swap! state update :writes conj
           [(if (pos? (:tx-depth @state)) :inside :outside) q]))
  (cond
    (:insert-into q) (insert! state q)
    (:delete-from q) (delete! state q)
    (:update q) (update! state q)
    (:select q) (select! state q)
    :else []))

(defrecord FakeDb [state]
  db/DbAccess
  (query [_ q] (run state q))
  (query-one [_ q] (first (run state q)))
  (in-transaction [_ callback]
    (let [snapshot @state]
      (swap! state update :tx-depth inc)
      (try
        (let [result (callback (fn [q] (run state q)))]
          (swap! state update :tx-depth dec)
          result)
        (catch Exception e
          (reset! state snapshot)
          (throw e))))))

(defn new-db
  []
  (let [state (atom (initial-state))]
    {:db (->FakeDb state)
     :state state}))

(defn writes
  [state]
  (:writes @state))

(defn add-topic!
  [state name]
  (let [id (:next-topic-id @state)]
    (swap! state (fn [s]
                   (-> s
                       (assoc-in [:learn_topics id] {:id id :name name})
                       (update :next-topic-id inc))))
    id))

(defn add-row!
  [state table row]
  (swap! state update table merge (into {} (map (juxt :id identity)) [row]))
  row)
