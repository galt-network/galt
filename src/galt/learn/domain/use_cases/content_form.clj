(ns galt.learn.domain.use-cases.content-form
  (:require [clojure.string :as str]
            [galt.learn.domain.curriculum-repository :as cr]
            [galt.learn.domain.module-repository :as mr]
            [galt.learn.domain.slug :as slug]
            [galt.learn.domain.topics :as topics]))

(defn parse-form
  [params]
  (let [title (str/trim (str (:title params)))
        slug (str/trim (str (:slug params)))]
    {:title title
     :slug (if (str/blank? slug) (slug/slug-from-title title) slug)
     :summary (str/trim (str (:summary params)))
     :topics (topics/normalize (:topics params))
     :content (:content params)
     :thumbnail-key (:thumbnail-key params)}))

(defn validate
  ([content] (validate content {}))
  ([{:keys [title slug summary topics content]} {:keys [slug-taken-by]}]
  (cond-> []
    (not (<= 1 (count title) 120)) (conj "Title must be 1 to 120 characters.")
    (slug/reserved-slugs slug) (conj "Slug is reserved.")
    (not (or (slug/reserved-slugs slug) (slug/valid-slug? slug)))
    (conj "Slug must be lowercase words joined by hyphens.")
    (not (<= 1 (count summary) 320)) (conj "Summary must be 1 to 320 characters.")
    (> (count topics) topics/max-topics)
    (conj (str "A Module or Curriculum can have at most " topics/max-topics " topics."))
    (some #(> (count %) topics/max-topic-length) topics)
    (conj (str "A Topic must be at most " topics/max-topic-length " characters."))
    (> (count (str content)) 200000) (conj "Content must be at most 200000 characters.")
    (some? slug-taken-by)
    (conj (str "That slug is already used by " (:title slug-taken-by) ".")))))

(defn- ids
  [value]
  (->> (cond
         (string? value) (str/split value #",")
         (sequential? value) value
         (nil? value) []
         :else [value])
       (keep #(cond
                (uuid? %) %
                (string? %) (parse-uuid (str/trim %))
                :else nil))
       vec))

(defn ordered-ids
  [params checked-key order-key]
  (let [checked (set (ids (get params checked-key)))
        order (ids (get params order-key))]
    (->> (concat order (ids (get params checked-key)))
         (filter checked)
         (distinct)
         vec)))

(defn move-order
  [move order]
  (let [[id direction] (str/split (str move) #":")
        id (parse-uuid (str id))
        index (.indexOf ^java.util.List order id)
        target (if (= direction "up") (dec index) (inc index))]
    (if (or (neg? index) (neg? target) (>= target (count order)))
      order
      (-> order
          (assoc index (nth order target))
          (assoc target (nth order index))))))

(defn top-topics
  "The three most common topics among items, by count then alphabetically."
  [items]
  (->> items
       (mapcat :topics)
       (map str/lower-case)
       frequencies
       (sort-by (fn [[topic n]] [(- n) topic]))
       (take 3)
       (mapv first)))

(defn- finish
  [errors result-fn]
  (if (seq errors)
    [:error nil errors]
    [:ok (result-fn) nil]))

(defn create-module
  [{:keys [module-repo]} params publish-at]
  (let [module (parse-form params)]
    (finish (validate module
                      {:slug-taken-by (slug/conflict
                                       (mr/find-module-by-slug module-repo (:slug module))
                                       nil)})
            #(mr/add-module module-repo (assoc module :publish-at publish-at)
                           (ordered-ids params :lesson-ids :lesson-order)))))

(defn update-module
  [{:keys [module-repo]} id params publish-at]
  (let [module (parse-form params)
        lesson-ids (-> params
                       (ordered-ids :lesson-ids :lesson-order)
                       (cond->> (:move params) (move-order (:move params))))]
    (finish (validate module
                      {:slug-taken-by (slug/conflict
                                       (mr/find-module-by-slug module-repo (:slug module))
                                       id)})
            #(do (mr/update-module module-repo id (assoc module :publish-at publish-at) lesson-ids)
                 (assoc module :id id :lesson-ids lesson-ids)))))

(defn create-curriculum
  [{:keys [curriculum-repo]} params publish-at]
  (let [curriculum (parse-form params)]
    (finish (validate curriculum
                      {:slug-taken-by (slug/conflict
                                       (cr/find-curriculum-by-slug curriculum-repo (:slug curriculum))
                                       nil)})
            #(cr/add-curriculum curriculum-repo (assoc curriculum :publish-at publish-at)
                               (ordered-ids params :module-ids :module-order)))))

(defn update-curriculum
  [{:keys [curriculum-repo]} id params publish-at]
  (let [curriculum (parse-form params)
        module-ids (-> params
                       (ordered-ids :module-ids :module-order)
                       (cond->> (:move params) (move-order (:move params))))]
    (finish (validate curriculum
                      {:slug-taken-by (slug/conflict
                                       (cr/find-curriculum-by-slug curriculum-repo (:slug curriculum))
                                       id)})
            #(do (cr/update-curriculum curriculum-repo id (assoc curriculum :publish-at publish-at) module-ids)
                (assoc curriculum :id id :module-ids module-ids)))))
