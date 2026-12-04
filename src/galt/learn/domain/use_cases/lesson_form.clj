(ns galt.learn.domain.use-cases.lesson-form
  (:require
    [clojure.spec.alpha :as s]
    [clojure.string :as str]
    [galt.learn.domain.entities.lesson :as lesson]
    [galt.learn.domain.lesson-repository :as repo]))

(def ^:private slug-pattern #"[^a-z0-9]+")

(defn slug-from-title
  [title]
  (-> (str/join "-" (take 4 (str/split (or title "") #"\s+")))
      str/lower-case
      (str/replace slug-pattern "-")
      (str/replace #"^-+|-+$" "")))

(defn normalize-topics
  [topics]
  (->> (str/split (or topics "") #",")
       (map str/trim)
       (remove str/blank?)
       (reduce (fn [acc topic]
                 (if (some #(= (str/lower-case %) (str/lower-case topic)) acc)
                   acc
                   (conj acc topic)))
               [])))

(defn parse-form
  [params]
  (let [title (str/trim (or (:title params) " "))
        slug (str/trim (or (:slug params) " "))]
    {:title title
     :slug (if (str/blank? slug) (slug-from-title title) slug)
     :summary (str/trim (or (:summary params) ""))
     :topics (normalize-topics (:topics params))
     :content (or (:content params) "")
     :reward-obj (parse-long (or (:reward-obj params) "0"))}))

(defn validate
  [{:keys [title slug summary topics content reward-obj]} {:keys [slug-taken-by]}]
  (cond-> []
    (not (s/valid? ::lesson/title title))
    (conj "Title must be 1 to 120 characters.")

    (not (s/valid? ::lesson/slug slug))
    (conj "Slug must be lowercase words separated by single hyphens, at most 80 characters.")

    slug-taken-by
    (conj (str "That slug is already used by " (:title slug-taken-by) "."))

    (not (s/valid? ::lesson/summary (when-not (str/blank? summary) summary)))
    (conj "Summary must be at most 320 characters.")

    (not (s/valid? ::lesson/topics topics))
    (conj "Use at most 12 topics, each 1 to 30 characters.")

    (not (s/valid? ::lesson/content content))
    (conj "Content must be at most 200000 characters.")

    (not (s/valid? ::lesson/reward-obj reward-obj))
    (conj "Reward must be a whole number of OBJ, zero or more.")))

(defn- conflict
  [lesson-repo {:keys [slug]} id]
  (when-not (str/blank? slug)
    (when-let [existing (repo/find-lesson-by-slug lesson-repo slug)]
      (when (not= id (:id existing))
        existing))))

(defn create-lesson
  [{:keys [lesson-repo gen-uuid]} params]
  (let [lesson (parse-form params)
        errors (validate lesson {:slug-taken-by (conflict lesson-repo lesson nil)})]
    (if (seq errors)
      [:error nil errors]
      [:ok (repo/add-lesson lesson-repo (assoc lesson :id (gen-uuid))) nil])))

(defn update-lesson
  [{:keys [lesson-repo]} id params]
  (let [lesson (parse-form params)
        errors (validate lesson {:slug-taken-by (conflict lesson-repo lesson id)})]
    (if (seq errors)
      [:error nil errors]
      [:ok (repo/update-lesson lesson-repo id lesson) nil])))
