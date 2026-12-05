(ns galt.learn.adapters.topic-links)

(def ^:private link-tables
  {:lesson {:table :learn_lesson_topics :item-column :lesson_id}
   :module {:table :learn_module_topics :item-column :module_id}
   :curriculum {:table :learn_curriculum_topics :item-column :curriculum_id}})

(defn- unqualified
  [row]
  (into {} (map (fn [[k v]] [(keyword (name k)) v])) row))

(defn topics-by-item
  [q kind ids]
  (let [{:keys [table item-column]} (link-tables kind)]
    (if (seq ids)
      (->> (q {:select [item-column [:t.name :topic_name]]
               :from [[table :lt]]
               :join [[:learn_topics :t] [:= :t.id :lt.topic_id]]
               :where [:in item-column (vec ids)]
               :order-by [[item-column :asc] [:t.name :asc]]})
           (map unqualified)
           (reduce (fn [acc row]
                     (update acc (get row item-column) (fnil conj []) (:topic_name row)))
                   {})
           (into {}))
      {})))

(defn topics-for
  [q kind id]
  (get (topics-by-item q kind [id]) id []))

(defn with-topics
  [q kind item]
  (when item
    (assoc item :topics (topics-for q kind (:id item)))))

(defn- clear-links!
  [q table parent-column parent-id]
  (q {:delete-from [table] :where [:= parent-column parent-id]}))

(defn save-topic-links!
  [q kind item-id names]
  (let [{:keys [table item-column]} (link-tables kind)]
    (clear-links! q table item-column item-id)
    (doseq [name names]
      (let [topic (first (q {:insert-into [:learn_topics]
                             :values [{:name name}]
                             :on-conflict [:name]
                             :do-update-set {:name :excluded.name}
                             :returning [:id]}))
            topic-id (:id (unqualified topic))]
        (q {:insert-into [table]
            :values [{item-column item-id :topic_id topic-id}]
            :on-conflict [item-column :topic_id]
            :do-nothing true})))))

(defn save-child-links!
  [q table parent-column parent-id child-column child-ids]
  (clear-links! q table parent-column parent-id)
  (doseq [[position child-id] (map-indexed vector (distinct child-ids))]
    (q {:insert-into [table]
        :values [{parent-column parent-id child-column child-id :position (inc position)}]})))
