(ns galt.learn.adapters.fake-db
  (:require [clojure.string :as str]
            [galt.core.adapters.db-access :as db])
  (:import (java.time LocalDateTime)))

(def ^:private item-tables
  #{:learn_lessons :learn_modules :learn_curricula
    :learn_quizzes :learn_quiz_questions :learn_quiz_answers
    :learn_lesson_progress :learn_quiz_takes
    :learn_quiz_take_answers :learn_lesson_obj_rewards})

(def ^:private unique-keys
  {:learn_lesson_progress [:user_id :lesson_id]
   :learn_quiz_take_answers [:take_id :question_id]
   :learn_lesson_obj_rewards [:user_id :lesson_id]})

(def ^:private cascade-children
  {:learn_lessons [[:learn_quizzes :lesson_id]
                   [:learn_lesson_progress :lesson_id]
                   [:learn_quiz_takes :lesson_id]
                   [:learn_lesson_obj_rewards :lesson_id]]
   :learn_quizzes [[:learn_quiz_questions :quiz_id]
                   [:learn_quiz_takes :quiz_id]]
   :learn_quiz_questions [[:learn_quiz_answers :question_id]
                          [:learn_quiz_take_answers :question_id]]
   :learn_quiz_answers [[:learn_quiz_take_answers :answer_id]]
   :learn_quiz_takes [[:learn_quiz_take_answers :take_id]]})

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
   :learn_quizzes {}
   :learn_quiz_questions {}
   :learn_quiz_answers {}
   :learn_lesson_progress {}
   :learn_quiz_takes {}
   :learn_quiz_take_answers {}
   :learn_lesson_obj_rewards {}
   :learn_topics {}
   :learn_lesson_topics #{}
   :learn_module_topics #{}
   :learn_curriculum_topics #{}
   :learn_module_lessons #{}
   :learn_curriculum_modules #{}
   :next-topic-id 1
   :tx-depth 0
   :writes []})

(declare eval-where)

(defn- select-returning
  [returning rows]
  (if (or (nil? returning) (= [:*] returning))
    rows
    (mapv #(select-keys % returning) rows)))

(defn- conflict-match?
  [existing unique-cols row]
  (when unique-cols
    (some (fn [existing-row]
            (= (select-keys existing-row unique-cols)
               (select-keys row unique-cols)))
          (vals existing))))

(defn- insert-item!
  [state table rows returning do-nothing?]
  (let [unique-cols (get unique-keys table)
        inserted (reduce
                  (fn [acc row]
                    (let [existing (get @state table)]
                      (if (conflict-match? existing unique-cols row)
                        (if do-nothing?
                          acc
                          (throw (ex-info (str "Unique constraint violation on " table) {:row row})))
                        (let [full-row (cond-> (assoc row :id (or (:id row) (random-uuid)))
                                         (nil? (:created_at row)) (assoc :created_at (LocalDateTime/now)))]
                          (swap! state assoc-in [table (:id full-row)] full-row)
                          (conj acc full-row)))))
                  []
                  rows)]
    (select-returning returning inserted)))

(defn- insert-topic!
  [state rows returning do-nothing? do-update-set]
  (let [result (mapv (fn [{:keys [name]}]
                       (if-let [[id _] (first (filter (fn [[_ row]] (= name (:name row)))
                                                      (:learn_topics @state)))]
                         (when (or do-update-set (not do-nothing?)) {:id id})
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
      (contains? item-tables table) (insert-item! state table rows returning (boolean (:do-nothing q)))
      (= :learn_topics table) (insert-topic! state rows returning (:do-nothing q) (:do-update-set q))
      (contains? link-tables table) (insert-link! state table rows)
      :else (throw (ex-info (str "Unsupported insert table: " table) {:query q})))))

(defn- cascade-delete-item!
  [state table id]
  (swap! state update table dissoc id)
  (doseq [[link-table {:keys [parent]}] link-tables]
    (swap! state update link-table
           (fn [rows] (into #{} (remove #(= id (get % parent))) rows))))
  (doseq [[child-table fk] (get cascade-children table)]
    (doseq [child-id (->> (get @state child-table)
                          (keep (fn [[cid row]] (when (= id (get row fk)) cid))))]
      (cascade-delete-item! state child-table child-id))))

(defn- delete!
  [state q]
  (let [table (first (:delete-from q))
        where (:where q)]
    (cond
      (contains? link-tables table)
      (swap! state update table
             (fn [rows] (into #{} (remove #(eval-where % where)) rows)))

      (contains? item-tables table)
      (doseq [id (->> (get @state table)
                      (keep (fn [[id row]] (when (eval-where row where) id))))]
        (cascade-delete-item! state table id))

      :else (throw (ex-info (str "Unsupported delete table: " table) {:query q})))
    []))

(defn- update!
  [state q]
  (let [table (first (:update q))
        where (:where q)
        updates (for [[id row] (get @state table)
                      :when (eval-where row where)]
                  [id (merge row (:set q))])]
    (doseq [[id row] updates]
      (swap! state assoc-in [table id] row))
    (if (:returning q) (mapv second updates) [])))

(defn- column-value
  [row column]
  (let [k (keyword (last (str/split (name column) #"\.")))]
    (or (get row k)
        (get row (keyword (str/replace (name k) "_" "-"))))))

(defn- eval-expr
  [row expr]
  (cond
    (keyword? expr) (column-value row expr)
    (vector? expr) (let [[op & args] expr
                         args (map #(eval-expr row %) args)]
                     (case op
                       :strpos (if (str/includes? (str (first args)) (str (second args))) 1 0)
                       (throw (ex-info (str "Unsupported expression: " expr) {:expr expr}))))
    :else expr))

(defn- sql-equals
  [a b]
  (if (nil? b)
    (nil? a)
    (and (some? a) (= a b))))

(defn- sql-compare
  [f a b]
  (when (and (some? a) (some? b))
    (f (compare a b) 0)))

(defn- eval-where
  [row expr]
  (if (nil? expr)
    true
    (let [[op & args] expr]
      (case op
        :and (every? #(eval-where row %) args)
        :or (some #(eval-where row %) args)
        := (sql-equals (eval-expr row (first args)) (eval-expr row (second args)))
        :> (sql-compare > (eval-expr row (first args)) (eval-expr row (second args)))
        :>= (sql-compare >= (eval-expr row (first args)) (eval-expr row (second args)))
        :< (sql-compare < (eval-expr row (first args)) (eval-expr row (second args)))
        :<= (sql-compare <= (eval-expr row (first args)) (eval-expr row (second args)))
        :in (contains? (set (second args)) (eval-expr row (first args)))
        :not-in (not (contains? (set (second args)) (eval-expr row (first args))))
        (throw (ex-info (str "Unsupported where operator: " op) {:where expr}))))))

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

(defn- order-value
  [row column]
  (column-value row column))

(defn- compare-order
  [a b]
  (cond
    (and (nil? a) (nil? b)) 0
    (nil? a) 1
    (nil? b) -1
    :else (compare a b)))

(defn- apply-order-by
  [q rows]
  (if-let [order-by (:order-by q)]
    (sort (fn [a b]
            (loop [[[column direction] & more] order-by]
              (if column
                (let [result (compare-order (order-value a column) (order-value b column))]
                  (if (zero? result)
                    (recur more)
                    (if (= direction :desc) (- result) result)))
                0)))
          rows)
    rows))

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
      (assoc row :topic_name (:name topic) :name (:name topic)))))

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
           (apply-order-by q)
           (map #(project % select))
           (apply-limit q))

      (some? table)
      (let [rows (if (contains? link-tables table)
                   (seq (get @state table))
                   (vals (get @state table)))]
        (->> rows
             (filter #(eval-where % (:where q)))
             (apply-order-by q)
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
