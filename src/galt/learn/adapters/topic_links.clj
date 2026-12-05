(ns galt.learn.adapters.topic-links
  (:require [clojure.string :as str]))

(def ^:private link-tables
  {:lesson {:table :learn_lesson_topics :item-column :lesson_id}
   :module {:table :learn_module_topics :item-column :module_id}
   :curriculum {:table :learn_curriculum_topics :item-column :curriculum_id}})

(defn- unqualified
  [row]
  (into {} (map (fn [[k v]] [(keyword (name k)) v])) row))

(defn normalize-names
  [names]
  (->> names
       (map #(-> % str str/trim str/lower-case))
       (remove str/blank?)
       distinct
       vec))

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
           (into {}
                 (map (fn [[id names]] [id (vec (sort names))]))))
      {})))

(defn topics-for
  [q kind id]
  (get (topics-by-item q kind [id]) id []))

(defn save-links!
  [q kind item-id names]
  (let [{:keys [table item-column]} (link-tables kind)]
    (q {:delete-from [table] :where [:= item-column item-id]})
    (doseq [name (normalize-names names)]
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
