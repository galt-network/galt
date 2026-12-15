(ns galt.learn.domain.use-cases.lesson-form
  (:require
    [charred.api :as charred]
    [clojure.string :as str]
    [galt.learn.domain.entities.lesson :as lesson-entity]
    [galt.learn.domain.lesson-repository :as repo]
    [galt.learn.domain.slug :as slug]
    [galt.learn.domain.topics :as topics]))

(defn- fetch
  [params k]
  (or (get params k) (get params (name k))))

(def slug-from-title slug/slug-from-title)

(def valid-slug? slug/valid-slug?)

(defn- parse-optional-uuid
  [v]
  (when (and (string? v) (not (str/blank? v)))
    (parse-uuid v)))

(defn- parse-quiz-answer
  [correct-index idx answer]
  {:id (parse-optional-uuid (get answer "id"))
   :body (str/trim (str (get answer "body")))
   :correct? (= idx correct-index)})

(defn- parse-quiz-question
  [question]
  (let [correct-index (when (number? (get question "correctIndex"))
                        (long (get question "correctIndex")))
        answers (get question "answers")]
    {:id (parse-optional-uuid (get question "id"))
     :prompt (str/trim (str (get question "prompt")))
     :answers (if (sequential? answers)
                (vec (map-indexed (partial parse-quiz-answer correct-index) answers))
                [])}))

(defn- parse-quiz
  [raw]
  (when-let [data (and (string? raw)
                       (not (str/blank? raw))
                       (try (charred/read-json raw) (catch Exception _ nil)))]
    (when (map? data)
      {:disabled (not (true? (get data "enabled")))
       :questions (if (sequential? (get data "questions"))
                    (mapv parse-quiz-question (get data "questions"))
                    [])})))

(defn- parse-markdown-images
  [params]
  (let [raw (fetch params :markdown-images)]
    (when (map? raw)
      (not-empty
       (into {}
             (keep (fn [[source key]]
                     (when (and (string? source) (string? key) (not (str/blank? key)))
                       [source key])))
             raw)))))

(defn parse-form
  [params]
  (let [title (str/trim (str (fetch params :title)))
        slug (str/trim (str (fetch params :slug)))
        raw-reward (str/trim (str (fetch params :reward-obj)))
        quiz (parse-quiz (fetch params :quiz-json))
        markdown-images (parse-markdown-images params)]
    (cond-> {:title title
             :slug (if (str/blank? slug) (slug-from-title title) slug)
             :summary (str/trim (str (fetch params :summary)))
             :topics (topics/normalize (fetch params :topics))
             :content (str (fetch params :content))
             :thumbnail-key (some-> (fetch params :thumbnail-key) str/trim not-empty)
             :video-url (some-> (fetch params :video-url) str/trim not-empty)
             :video-key (some-> (fetch params :video-key) str/trim not-empty)
             :reward-obj (if (str/blank? raw-reward) 0 (parse-long raw-reward))
             :is-free (contains? #{"true" "on" "1" true} (fetch params :is-free))}
      (some? quiz) (assoc :quiz quiz)
      markdown-images (assoc :markdown-images markdown-images))))

(defn- validate-quiz-question
  [n {:keys [prompt answers]}]
  (cond-> []
    (not (<= 1 (count prompt) lesson-entity/max-quiz-prompt-length))
    (conj (str "Question " n " prompt must be 1 to " lesson-entity/max-quiz-prompt-length " characters."))

    (not (<= lesson-entity/min-quiz-answers (count answers) lesson-entity/max-quiz-answers))
    (conj (str "Question " n " must have " lesson-entity/min-quiz-answers
               " to " lesson-entity/max-quiz-answers " answers."))

    (some #(not (<= 1 (count (:body %)) lesson-entity/max-quiz-answer-length)) answers)
    (conj (str "Question " n " answers must each be 1 to " lesson-entity/max-quiz-answer-length " characters."))

    (not= 1 (count (filter :correct? answers)))
    (conj (str "Question " n " must mark exactly 1 correct answer."))))

(defn- validate-quiz
  [{:keys [disabled questions] :as quiz}]
  (when (and quiz (not disabled))
    (into (if (<= lesson-entity/min-quiz-questions
                  (count questions)
                  lesson-entity/max-quiz-questions)
            []
            [(str "Quiz must have " lesson-entity/min-quiz-questions
                  " to " lesson-entity/max-quiz-questions " questions.")])
          (mapcat #(validate-quiz-question (inc %1) %2)
                  (range)
                  questions))))

(defn validate
  [{:keys [title slug summary topics content video-url reward-obj quiz]} {:keys [slug-taken-by]}]
  (-> (cond-> []
        (not (<= 1 (count title) 120)) (conj "Title must be 1 to 120 characters.")
        (slug/reserved-slugs slug) (conj "Slug is reserved.")
        (not (or (slug/reserved-slugs slug) (valid-slug? slug))) (conj "Slug must be lowercase words joined by hyphens.")
        (and summary (> (count summary) 320)) (conj "Summary must be at most 320 characters.")
        (or (> (count topics) topics/max-topics)
            (some #(not (<= 1 (count %) topics/max-topic-length)) topics))
        (conj (str "A Lesson can have at most " topics/max-topics
                   " topics of at most " topics/max-topic-length " characters."))
        (and content (> (count content) 200000)) (conj "Content must be at most 200000 characters.")
        (and video-url (> (count video-url) 2000)) (conj "The video URL must be at most 2000 characters.")
        (or (not (int? reward-obj)) (neg? reward-obj)) (conj "Reward must be a whole number of OBJ.")
        (some? slug-taken-by) (conj (str "That slug is already used by " (:title slug-taken-by) ".")))
      (into (validate-quiz quiz))))

(defn- conflict
  [lesson-repo slug id]
  (when-let [other (repo/find-lesson-by-slug lesson-repo slug)]
    (when (not= (:id other) id)
      other)))

(defn validate-command
  [lesson-repo command]
  (validate command {:slug-taken-by (conflict lesson-repo (:slug command) (:id command))}))

(defn- finish
  [lesson-repo command publish-at]
  (let [errors (validate-command lesson-repo command)]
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
