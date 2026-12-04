(ns galt.learn.domain.use-cases.lesson-form
  (:require
    [clojure.string :as str]
    [galt.learn.domain.lesson-repository :as repo]))

(def ^:private max-topics 12)
(def ^:private max-slug-length 80)

(defn- fetch
  [params k]
  (or (get params k) (get params (name k))))

(defn slug-from-title
  [title]
  (let [words (take 4 (str/split (str/lower-case (str title)) #"\s+"))]
    (-> (str/join "-" words)
        (str/replace #"[^a-z0-9-]" "-")
        (str/replace #"-+" "-")
        (str/replace #"^-+|-+$" ""))))

(defn normalize-topics
  [text]
  (->> (str/split (str text) #",")
       (map str/trim)
       (remove str/blank?)
       (reduce (fn [acc topic]
                 (if (some #(= (str/lower-case %) (str/lower-case topic)) acc)
                   acc
                   (conj acc topic)))
               [])))

(defn valid-slug?
  [slug]
  (and (string? slug)
       (<= 1 (count slug) max-slug-length)
       (re-matches #"[a-z0-9]+(-[a-z0-9]+)*" slug)))

(defn parse-form
  [params]
  (let [title (str/trim (str (fetch params :title)))
        slug (str/trim (str (fetch params :slug)))
        raw-reward (str/trim (str (fetch params :reward-obj)))]
    {:title title
     :slug (if (str/blank? slug) (slug-from-title title) slug)
     :summary (str/trim (str (fetch params :summary)))
     :topics (normalize-topics (fetch params :topics))
     :content (str (fetch params :content))
     :thumbnail-key (some-> (fetch params :thumbnail-key) str/trim not-empty)
     :video-url (some-> (fetch params :video-url) str/trim not-empty)
     :video-key (some-> (fetch params :video-key) str/trim not-empty)
     :reward-obj (if (str/blank? raw-reward) 0 (parse-long raw-reward))}))

(defn validate
  [{:keys [title slug summary topics content video-url reward-obj]} {:keys [slug-taken-by]}]
  (cond-> []
    (not (<= 1 (count title) 120)) (conj "Title must be 1 to 120 characters.")
    (not (valid-slug? slug)) (conj "Slug must be lowercase words joined by hyphens.")
    (and summary (> (count summary) 320)) (conj "Summary must be at most 320 characters.")
    (or (> (count topics) max-topics)
        (some #(not (<= 1 (count %) 30)) topics)) (conj "A Lesson can have at most 12 topics of at most 30 characters.")
    (and content (> (count content) 200000)) (conj "Content must be at most 200000 characters.")
    (and video-url (> (count video-url) 2000)) (conj "The video URL must be at most 2000 characters.")
    (or (not (int? reward-obj)) (neg? reward-obj)) (conj "Reward must be a whole number of OBJ.")
    (some? slug-taken-by) (conj (str "That slug is already used by " (:title slug-taken-by) "."))))

(defn- conflict
  [lesson-repo slug id]
  (when-let [other (repo/find-lesson-by-slug lesson-repo slug)]
    (when (not= (:id other) id)
      other)))

(defn- finish
  [lesson-repo command publish-at]
  (let [errors (validate command {:slug-taken-by (conflict lesson-repo (:slug command) (:id command))})]
    (if (seq errors)
      [:error nil errors]
      [:ok (assoc command :publish-at publish-at) nil])))

(defn create-lesson
  [{:keys [lesson-repo gen-uuid]} command publish-at]
  (let [lesson (assoc (parse-form command) :id (gen-uuid) :publish-at publish-at)
        [status result errors] (finish lesson-repo lesson publish-at)]
    (if (= :ok status)
      (do (repo/add-lesson lesson-repo result)
          [:ok result nil])
      [status result errors])))

(defn update-lesson
  [{:keys [lesson-repo]} command publish-at]
  (let [lesson (assoc (parse-form command) :id (:id command))
        [status result errors] (finish lesson-repo lesson publish-at)]
    (if (= :ok status)
      (do (repo/update-lesson lesson-repo (:id command) (dissoc result :id))
          [:ok result nil])
      [status result errors])))
