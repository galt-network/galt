(ns galt.learn.domain.use-cases.import-package
  (:require
    [charred.api :as charred]
    [clj-yaml.core :as yaml]
    [clojure.string :as str]
    [galt.core.domain.use-cases.upload-asset :as upload-asset]
    [galt.learn.domain.entities.lesson :as lesson-entity]
    [galt.learn.domain.package-path :as package-path]
    [galt.learn.domain.slug :as slug]
    [galt.learn.domain.topics :as topics]
    [nextjournal.markdown :as md])
  (:import (java.net URLDecoder)))

(def max-package-bytes (* 150 1024 1024))
(def max-package-files 200)

(def ^:private image-content-types
  (into {}
        (filter (fn [[_ content-type]] (= :image (upload-asset/category-of content-type))))
        upload-asset/extension->content-type))

(def ^:private video-content-types
  (into {}
        (filter (fn [[_ content-type]] (= :video (upload-asset/category-of content-type))))
        upload-asset/extension->content-type))

(def ^:private common-known-keys #{"title" "summary" "topics" "thumbnail"})

(def ^:private kind-config
  {:lesson {:label "Lesson"
            :known-keys (conj common-known-keys "video" "quiz")
            :mismatches [["lessons" :module] ["modules" :curriculum]]}
   :module {:label "Module"
            :known-keys (conj common-known-keys "lessons")
            :mismatches [["video" :lesson] ["quiz" :lesson] ["modules" :curriculum]]
            :reference {:field "lessons"
                        :singular "Lesson"
                        :example "[sound-money]"
                        :value-key :lessons
                        :ids-key :lesson-ids
                        :find-key :find-lesson-by-slug}}
   :curriculum {:label "Curriculum"
                :known-keys (conj common-known-keys "modules")
                :mismatches [["video" :lesson] ["quiz" :lesson] ["lessons" :module]]
                :reference {:field "modules"
                            :singular "Module"
                            :example "[liberalism-101]"
                            :value-key :modules
                            :ids-key :module-ids
                            :find-key :find-module-by-slug}}})

(def ^:private quiz-question-keys #{"question" "answers" "correct"})
(def ^:private quiz-file-extensions #{"json" "yaml" "yml"})

(def ^:private path-error-messages
  {:blank "must not be blank"
   :url "must be a package-relative file path, not a URL"
   :absolute "must be a relative path without a leading slash"
   :backslash "must use forward slashes"
   :escape "escapes the package"
   :empty "does not name a file"})

(defn- file-size
  [{:keys [bytes size content]}]
  (long (or size
            (when bytes (alength ^bytes bytes))
            (when (string? content) (count (.getBytes ^String content "UTF-8")))
            0)))

(defn- readme-string
  [readme]
  (when-let [bs (:bytes readme)]
    (String. ^bytes bs "UTF-8")))

(defn- split-frontmatter
  [s]
  (if-let [start (re-find #"\A---\r?\n" s)]
    (let [start-count (count start)
          matcher (re-matcher #"(?m)^---\r?(?:\n|\z)" s)]
      (.region matcher start-count (count s))
      (if (.find matcher)
        {:frontmatter (subs s start-count (.start matcher))
         :body (subs s (.end matcher))}
        {:error "README.md must close its YAML frontmatter with a --- line."}))
    {:error "README.md must begin with YAML frontmatter between --- lines."}))

(defn- stringify-keys
  [m]
  (into {}
        (map (fn [[k v]]
               [(cond (keyword? k) (name k)
                      (string? k) k
                      :else (str k))
                v]))
        m))

(defn- parse-frontmatter
  [s]
  (try
    (let [parsed (yaml/parse-string (:frontmatter s))]
      (if (map? parsed)
        {:frontmatter (stringify-keys parsed)
         :body (:body s)}
        {:error "README.md YAML frontmatter must be a mapping of fields."}))
    (catch Exception e
      {:error (str "README.md YAML frontmatter is broken: "
                   (or (.getMessage e) "could not parse YAML")
                   " Fix the YAML between the --- lines.")})))

(defn- parsed-readme
  [files]
  (when-let [readme-text (readme-string (get files "README.md"))]
    (let [split (split-frontmatter readme-text)]
      (if (:error split) split (parse-frontmatter split)))))

(defn- normalize-package-path
  [raw]
  (let [{:keys [error path]} (package-path/normalize-relative raw)]
    (if error
      {:error (get path-error-messages error)}
      {:path path})))

(defn- unsafe-file-path?
  [path]
  (or (str/blank? path)
      (package-path/absolute? path)
      (str/includes? path "\\")
      (package-path/traversal? path)))

(defn- string-field
  [{:keys [frontmatter]}
   field label max-length]
  (let [value (get frontmatter field)]
    (cond
      (not (contains? frontmatter field))
      {:error (str "README.md is missing required field \"" field "\". Add a non-blank "
                   label " to the frontmatter.")}

      (not (string? value))
      {:error (str "README.md field \"" field "\" must be text. Write " label
                   " as a quoted or plain string.")}

      (str/blank? (str/trim value))
      {:error (str "README.md field \"" field "\" must not be blank. Add " label
                   " to the frontmatter.")}

      (> (count (str/trim value)) max-length)
      {:error (str "README.md field \"" field "\" must be at most " max-length
                   " characters (currently " (count (str/trim value)) "). Shorten it.")}

      :else {:value (str/trim value)})))

(defn- topics-field
  [frontmatter]
  (let [value (get frontmatter "topics")]
    (cond
      (not (contains? frontmatter "topics"))
      {:error "README.md is missing required field \"topics\". Add a topics list, for example: topics: []"}

      (not (sequential? value))
      {:error "README.md field \"topics\" must be a list of Topic names, for example: [bitcoin, economics]."}

      (some #(not (string? %)) value)
      {:error "README.md field \"topics\" must contain only text Topic names."}

      :else
      (let [normalized (topics/normalize value)]
        (cond
          (> (count normalized) topics/max-topics)
          {:error (str "README.md has " (count normalized) " topics; keep at most "
                       topics/max-topics ". Remove extra topics.")}

          (some #(> (count %) topics/max-topic-length) normalized)
          {:error (str "README.md has a Topic longer than " topics/max-topic-length
                       " characters. Shorten the Topic names.")}

          :else {:topics normalized})))))

(defn- asset-extension
  [path]
  (some-> path (str/split #"\.") last str/lower-case))

(defn- describe-asset-file
  [raw files upload-config
   {:keys [content-types supported kind path-hint error-prefix subject field category]}]
  (let [{:keys [path error]} (normalize-package-path (str/trim raw))]
    (if error
      {:error (str error-prefix " " error ": " raw ". " path-hint)}
      (let [file (get files path)
            ext (asset-extension path)
            max-bytes (get upload-config (upload-asset/max-bytes-key category))]
        (cond
          (nil? file)
          {:path path
           :error (str (subject path) " was not found in the package. Add the file or fix the " field " path.")}

          (nil? (get content-types ext))
          {:path path
           :error (str (subject path) " must be a supported " supported
                       ". Convert it or choose a " kind " file.")}

          (> (file-size file) max-bytes)
          {:path path
           :error (str (subject path) " is too large. Use a " kind " under "
                       (quot max-bytes 1048576) " MB.")}

          :else
          {:path path
           :asset {:path path
                   :content-type (get content-types ext)
                   :size (file-size file)}})))))

(defn- image-asset-options
  [error-prefix subject field]
  {:category :image
   :content-types image-content-types
   :supported "image (JPEG, PNG, WebP, AVIF or GIF)"
   :kind "image"
   :path-hint "Use a path like assets/thumbnail.jpg inside the package."
   :error-prefix error-prefix
   :subject subject
   :field field})

(defn- thumbnail-field
  [frontmatter files upload-config]
  (let [value (get frontmatter "thumbnail")]
    (cond
      (not (contains? frontmatter "thumbnail"))
      {:error "README.md is missing required field \"thumbnail\". Add the package-relative path to an image file."}

      (not (string? value))
      {:error "README.md field \"thumbnail\" must be a package-relative path to an image file."}

      :else
      (describe-asset-file
       value files upload-config
       (image-asset-options
        "README.md field \"thumbnail\""
        #(str "Thumbnail \"" % "\"")
        "thumbnail")))))

(defn- video-field
  [frontmatter files upload-config]
  (if-not (contains? frontmatter "video")
    {}
    (let [value (get frontmatter "video")]
      (if-not (string? value)
        {:error "README.md field \"video\" must be a package-relative path to a video file."}
        (describe-asset-file
         value files upload-config
         {:category :video
          :content-types video-content-types
          :supported "video (MP4 or WebM)"
          :kind "video"
          :path-hint "Use a path like assets/video.mp4 inside the package."
          :error-prefix "README.md field \"video\""
          :subject #(str "Video \"" % "\"")
          :field "video"})))))

(defn- image-sources
  [node]
  (cond
    (map? node)
    (concat (when (= :image (:type node))
              (when-let [src (get-in node [:attrs :src])]
                [src]))
            (mapcat image-sources (:content node)))

    (sequential? node)
    (mapcat image-sources node)

    :else []))

(defn- external-image-source?
  [source]
  (boolean (re-find #"(?i)^https?://" source)))

(defn- decode-image-source
  [source]
  (try
    (URLDecoder/decode (str/replace source "+" "%2B") "UTF-8")
    (catch Exception _ source)))

(defn- markdown-images-check
  [body files upload-config]
  (let [sources (->> (if (str/blank? (str body))
                       []
                       (md/parse {:disable-inline-formulas true} (str body)))
                     (image-sources)
                     (filter #(and (string? %) (not (external-image-source? %))))
                     distinct)]
    (reduce
     (fn [{:keys [errors assets paths]} source]
       (let [check (describe-asset-file
                    (decode-image-source source) files upload-config
                    (image-asset-options
                     (str "README.md markdown image \"" source "\"")
                     #(str "README.md markdown image \"" source "\" (" % ")")
                     "image"))]
         (cond-> {:errors errors :assets assets :paths paths}
           (:error check) (update :errors conj (:error check))
           (:path check) (update :paths conj (:path check))
           (:asset check) (assoc-in [:assets source] (:asset check)))))
     {:errors [] :assets {} :paths []}
     sources)))

(defn referenced-paths
  "Package-relative files referenced by README.md for a remote source to fetch."
  [files]
  (let [readme-text (readme-string (get files "README.md"))
        parsed (when readme-text
                 (let [split (split-frontmatter readme-text)]
                   (when-not (:error split)
                     (parse-frontmatter split))))
        frontmatter (:frontmatter parsed)
        body (:body parsed)
        frontmatter-paths (keep (fn [field]
                                  (let [value (get frontmatter field)]
                                    (when (and (string? value) (not (str/blank? value)))
                                      (:path (normalize-package-path (str/trim value))))))
                                ["thumbnail" "video" "quiz"])
        image-paths (->> (if (str/blank? (str body))
                           []
                           (md/parse {:disable-inline-formulas true} (str body)))
                         (image-sources)
                         (filter #(and (string? %) (not (external-image-source? %))))
                         (map decode-image-source)
                         (keep #(some-> (normalize-package-path %) :path)))]
    (->> (concat frontmatter-paths image-paths)
         (remove #{"README.md"})
         distinct
         vec)))

(defn- find-reference
  [lookups find-key slug]
  (when-let [lookup (get lookups find-key)]
    (lookup slug)))

(defn- entries-check
  [field singular entries]
  (let [type-errors (vec
                     (keep-indexed
                      (fn [i entry]
                        (cond
                          (not (string? entry))
                          (str "README.md field \"" field "\" item " (inc i)
                               " must be a " singular " Slug written as text. Write the " singular
                               " Slug as a plain string.")

                          (str/blank? (str/trim entry))
                          (str "README.md field \"" field "\" item " (inc i)
                               " is blank. Remove it or write the " singular " Slug.")
                          :else nil))
                      entries))
        strings (vec (keep #(when (and (string? %) (not (str/blank? (str/trim %))))
                              (str/trim %))
                           entries))
        duplicates (->> strings
                        frequencies
                        (keep (fn [[slug n]] (when (> n 1) slug)))
                        vec)
        duplicate-errors (mapv (fn [slug]
                                 (str "README.md field \"" field "\" lists " singular " Slug \"" slug
                                      "\" more than once. Remove the duplicate entry."))
                               duplicates)]
    {:strings strings
     :errors (vec (concat type-errors duplicate-errors))}))

(defn- references-field
  [frontmatter lookups {:keys [field singular example value-key ids-key find-key]}]
  (let [value (get frontmatter field)
        empty-references {value-key [] ids-key []}]
    (cond
      (not (contains? frontmatter field))
      {:values []
       :errors [(str "README.md is missing required field \"" field "\". Add a " field
                     " list of " singular " Slugs, for example: " field ": []")]
       :references empty-references}

      (not (sequential? value))
      {:values []
       :errors [(str "README.md field \"" field "\" must be a list of " singular " Slugs, for example: "
                     field ": " example ".")]
       :references empty-references}

      :else
      (let [{:keys [strings errors]} (entries-check field singular (vec value))
            unique (vec (distinct strings))
            missing (filterv #(nil? (find-reference lookups find-key %)) unique)
            missing-errors (mapv (fn [slug]
                                   (str "README.md field \"" field "\" references " singular " Slug \"" slug
                                        "\" that was not found. Import the " singular " first or fix the Slug."))
                                 missing)
            resolved (vec (keep (fn [slug]
                                  (when-let [item (find-reference lookups find-key slug)]
                                    (assoc item :slug (or (:slug item) slug))))
                                unique))]
        {:values unique
         :errors (vec (concat errors missing-errors))
         :references {value-key resolved
                      ids-key (vec (keep :id resolved))}}))))

(defn- kind-mismatch-errors
  [kind frontmatter]
  (->> (get-in kind-config [kind :mismatches])
       (filter #(contains? frontmatter (first %)))
       (mapv (fn [[field other-kind]]
               (let [label (get-in kind-config [other-kind :label])]
                 (str "README.md looks like a " label " package (it has a \"" field
                      "\" field). Choose " label " or remove the " field " field."))))))

(defn- map-errors
  [label question unknown]
  (cond-> []
    (nil? question)
    (conj (str label " must be a map with \"question\", \"answers\" and \"correct\"."))

    (seq unknown)
    (conj (str label " has unknown field(s) "
               (str/join ", " (map #(str "\"" % "\"") unknown))
               ". Use only \"question\", \"answers\" and \"correct\"."))))

(defn- prompt-errors
  [label question]
  (when question
    (let [prompt (get question "question")]
      (cond
        (not (contains? question "question"))
        [(str label " is missing \"question\". Add a non-blank prompt.")]

        (not (string? prompt))
        [(str label " field \"question\" must be text. Write the prompt as a string.")]

        (str/blank? (str/trim prompt))
        [(str label " field \"question\" must not be blank. Add a prompt.")]

        (> (count (str/trim prompt)) lesson-entity/max-quiz-prompt-length)
        [(str label " prompt must be at most " lesson-entity/max-quiz-prompt-length
              " characters (currently " (count (str/trim prompt)) "). Shorten it.")]))))

(defn- answers-errors
  [label question]
  (when question
    (let [answers (get question "answers")]
      (cond
        (not (contains? question "answers"))
        [(str label " is missing \"answers\". Add a list of "
              lesson-entity/min-quiz-answers " to " lesson-entity/max-quiz-answers
              " answer choices.")]

        (not (sequential? answers))
        [(str label " field \"answers\" must be a list of "
              lesson-entity/min-quiz-answers " to " lesson-entity/max-quiz-answers
              " answer choices.")]

        (not (<= lesson-entity/min-quiz-answers
                 (count answers)
                 lesson-entity/max-quiz-answers))
        [(str label " must have " lesson-entity/min-quiz-answers " to "
              lesson-entity/max-quiz-answers " answers (currently "
              (count answers) "). Add or remove answer choices.")]

        :else
        (cond-> []
          (some #(not (string? %)) answers)
          (conj (str label " answers must be text strings."))

          (and (every? string? answers)
               (some #(str/blank? (str/trim %)) answers))
          (conj (str label " answers must not be blank."))

          (some #(and (string? %)
                      (> (count (str/trim %)) lesson-entity/max-quiz-answer-length))
                answers)
          (conj (str label " answers must each be at most "
                     lesson-entity/max-quiz-answer-length
                     " characters. Shorten them.")))))))

(defn- correct-errors
  [label question]
  (when question
    (let [correct (get question "correct")
          answers (get question "answers")
          answers-count (when (sequential? answers) (count answers))]
      (cond
        (not (contains? question "correct"))
        [(str label " is missing \"correct\". Add the zero-based index of exactly one correct answer.")]

        (sequential? correct)
        [(str label " must mark exactly one correct answer with \"correct\" (found "
              (count correct) "). Use one zero-based integer index.")]

        (not (integer? correct))
        [(str label " field \"correct\" must be a zero-based integer answer index.")]

        (and answers-count (zero? answers-count))
        [(str label " \"correct\" index " correct " is out of range because there are no answers.")]

        (and answers-count (not (<= 0 correct (dec answers-count))))
        [(str label " \"correct\" index " correct " is out of range. Use a zero-based index from 0 to "
              (dec answers-count) ".")]))))

(defn- quiz-question
  [n raw]
  (let [label (str "Quiz question " n)
        question (when (map? raw) (stringify-keys raw))
        unknown (when question
                  (->> (keys question)
                       (remove quiz-question-keys)
                       sort))
        errors (vec (concat (map-errors label question unknown)
                            (prompt-errors label question)
                            (answers-errors label question)
                            (correct-errors label question)))
        prompt (get question "question")
        answers (get question "answers")
        correct (get question "correct")]
    {:errors errors
     :question (when (and (empty? errors) (string? prompt) (sequential? answers))
                 {:id nil
                  :prompt (str/trim prompt)
                  :answers (mapv (fn [idx answer]
                                   {:id nil
                                    :body (str/trim answer)
                                    :correct? (= idx correct)})
                                 (range)
                                 answers)})}))

(defn- quiz-from-questions
  [label questions]
  (if-not (sequential? questions)
    {:errors [(str label " must be a list of question maps.")]}
    (let [questions (vec questions)
          count-errors (if (<= lesson-entity/min-quiz-questions
                               (count questions)
                               lesson-entity/max-quiz-questions)
                         []
                         [(str label " must have " lesson-entity/min-quiz-questions " to "
                               lesson-entity/max-quiz-questions " questions (currently "
                               (count questions) "). Add or remove questions.")])
          parsed (map-indexed (fn [idx question] (quiz-question (inc idx) question)) questions)
          errors (vec (concat count-errors (mapcat :errors parsed)))]
      (if (seq errors)
        {:errors errors}
        {:quiz {:disabled false
                :questions (mapv :question parsed)}}))))

(defn- parse-quiz-file
  [path extension text]
  (try
    (let [parsed (if (= extension "json")
                   (charred/read-json text)
                   (yaml/parse-string text))]
      (cond
        (not (map? parsed))
        {:errors [(str "Quiz file \"" path "\" must contain a map with a top-level \"quiz\" list.")]}

        :else
        (let [parsed (stringify-keys parsed)]
          (cond
            (not (contains? parsed "quiz"))
            {:errors [(str "Quiz file \"" path "\" is missing top-level \"quiz\". Add a \"quiz\" list of questions.")]}

            (not (sequential? (get parsed "quiz")))
            {:errors [(str "Quiz file \"" path "\" top-level \"quiz\" must be a list of questions.")]}

            :else
            (quiz-from-questions (str "Quiz file \"" path "\"") (get parsed "quiz"))))))
    (catch Exception e
      {:errors [(str "Quiz file \"" path "\" is not valid "
                     (if (= extension "json") "JSON" "YAML")
                     ": " (or (.getMessage e) "could not parse file")
                     ". Fix the quiz file.")]})))

(defn- quiz-field
  [frontmatter files]
  (if-not (contains? frontmatter "quiz")
    {:errors []}
    (let [value (get frontmatter "quiz")]
      (cond
        (sequential? value)
        (quiz-from-questions "README.md field \"quiz\"" value)

        (not (string? value))
        {:errors [(str "README.md field \"quiz\" must be a list of question maps or a "
                       "package-relative path to a .json, .yaml or .yml quiz file.")]}

        :else
        (let [normalized (normalize-package-path (str/trim value))]
          (if-let [error (:error normalized)]
            {:errors [(str "README.md field \"quiz\" " error ": " value
                           ". Use a path like quiz.yaml inside the package.")]}
            (let [path (:path normalized)
                  extension (some-> path (str/split #"\.") last str/lower-case)]
              (cond
                (not (contains? quiz-file-extensions extension))
                {:path path
                 :errors [(str "Quiz file \"" path "\" must end in .json, .yaml or .yml. "
                               "Rename it or convert the quiz file.")]}

                (nil? (get files path))
                {:path path
                 :errors [(str "Quiz file \"" path "\" was not found in the package. "
                               "Add the file or fix the quiz path.")]}

                :else
                (assoc (parse-quiz-file path extension
                                        (String. ^bytes (:bytes (get files path)) "UTF-8"))
                       :path path)))))))))

(defn- slug-error
  [name]
  (cond
    (str/blank? (str name))
    "The package folder name is missing. Rename the folder to a lowercase slug and upload it again."

    (contains? slug/reserved-slugs name)
    (str "Folder name \"" name "\" is a reserved Slug. Rename the folder to another lowercase slug and upload it again.")

    (not (slug/valid-slug? name))
    (str "Folder name \"" name "\" is not a valid Slug. Rename the folder to lowercase words joined by hyphens"
         " (for example \"sound-money\") and upload it again.")

    :else nil))

(defn- package-level-errors
  [{:keys [files]}]
  (let [total-size (reduce + 0 (map file-size (vals files)))]
    (cond-> []
      (> (count files) max-package-files)
      (conj (str "The package has " (count files) " files; keep at most " max-package-files
                 ". Remove extra files and upload it again."))

      (> total-size max-package-bytes)
      (conj "The package is larger than 150 MB. Remove or shrink large files and upload it again."))))

(defn- base-errors
  [{:keys [files] :as package} kind]
  (let [path-errors (->> (keys files)
                         (filter unsafe-file-path?)
                         sort
                         (mapv (fn [path]
                                 (str "Package file \"" path "\" escapes the package. Rename it to a path inside the folder or remove it."))))
        name-errors (when-let [err (slug-error (:name package))] [err])]
    (vec (concat name-errors
                 path-errors
                 (package-level-errors package)
                 (when-not (contains? kind-config kind)
                   ["The selected content type is not supported yet. Choose Lesson, Module or Curriculum and upload the package again."])))))

(defn- extra-files-warnings
  [files referenced-paths]
  (->> (keys files)
       (remove #{"README.md"})
       (remove (set referenced-paths))
       sort
       (mapv (fn [path]
               (str "Extra package file \"" path "\" was ignored. Remove it or keep it as a helper; it will not be uploaded.")))))

(defn- existing-topics-set
  [lookups topics]
  (when-let [find-existing-topics (:find-existing-topics lookups)]
    (set (find-existing-topics topics))))

(defn- topic-warnings
  [existing topics]
  (when existing
    (->> topics
         (remove existing)
         (mapv (fn [topic]
                 (str "Topic \"" topic "\" is not in the shared catalogue yet and will be created when you save."))))))

(defn- slug-warning
  [name slug-taken-by]
  (when (and slug-taken-by (not (slug-error name)))
    [(str "Slug \"" name "\" is already used by \"" (:title slug-taken-by)
          "\". Change the Slug before saving or the save will be rejected.")]))

(defn- validate-fields
  [parsed kind lookups upload-config reference-config files]
  (let [frontmatter (:frontmatter parsed)
        body (:body parsed)]
    {:title-check (string-field parsed "title" "title" 120)
     :summary-check (string-field parsed "summary" "summary" 320)
     :topics-check (topics-field frontmatter)
     :thumbnail-check (thumbnail-field frontmatter files upload-config)
     :video-check (when (= kind :lesson) (video-field frontmatter files upload-config))
     :image-checks (markdown-images-check body files upload-config)
     :quiz-check (when (= kind :lesson) (quiz-field frontmatter files))
     :references-check (when reference-config
                         (references-field frontmatter lookups reference-config))
     :mismatch-errors (kind-mismatch-errors kind frontmatter)}))

(defn- values-for
  [parsed name topics {:keys [title-check summary-check quiz-check references-check]} reference-config]
  (cond-> {:title (or (:value title-check) "")
           :slug (or name "")
           :summary (or (:value summary-check) "")
           :topics topics
           :content (:body parsed)}
    (:quiz quiz-check) (assoc :quiz (:quiz quiz-check))
    reference-config (assoc (:value-key reference-config)
                            (or (:values references-check) []))))

(defn- warnings-for
  [config frontmatter files name topics checks lookups]
  (vec (concat
        (->> (keys frontmatter)
             (remove (get config :known-keys #{}))
             (remove (set (map first (get config :mismatches))))
             sort
             (mapv (fn [key]
                     (str "README.md: unknown frontmatter field \"" key "\" was ignored."))))
        (extra-files-warnings
         files
         (concat [(:path (:thumbnail-check checks))
                  (:path (:video-check checks))
                  (:path (:quiz-check checks))]
                 (:paths (:image-checks checks))))
        (topic-warnings (existing-topics-set lookups topics) topics)
        (slug-warning name (:slug-taken-by lookups)))))

(defn- assets-for
  [{:keys [thumbnail-check video-check image-checks]}]
  (cond-> {}
    (:asset thumbnail-check) (assoc :thumbnail (:asset thumbnail-check))
    (:asset video-check) (assoc :video (:asset video-check))
    (seq (:assets image-checks)) (assoc :markdown-images (:assets image-checks))))

(defn validate-package
  [{:keys [name files] :as package} kind lookups]
  (let [upload-config (merge upload-asset/default-upload-config (:upload-config lookups))
        config (get kind-config kind)
        base (base-errors package kind)
        parsed (parsed-readme files)]
    (cond
      (nil? parsed)
      [:error nil (conj base "README.md is missing. Add README.md at the package root with YAML frontmatter and the Lesson body.")]

      (:error parsed)
      [:error nil (conj base (:error parsed))]

      :else
      (let [frontmatter (:frontmatter parsed)
            reference-config (:reference config)
            checks (validate-fields parsed kind lookups upload-config reference-config files)
            errors (vec (concat base
                                (:mismatch-errors checks)
                                (keep :error [(:title-check checks)
                                              (:summary-check checks)
                                              (:topics-check checks)
                                              (:thumbnail-check checks)
                                              (:video-check checks)])
                                (:errors (:image-checks checks))
                                (:errors (:quiz-check checks))
                                (:errors (:references-check checks))))
            topics (or (:topics (:topics-check checks)) [])]
        (if (seq errors)
          [:error nil errors]
          [:ok (cond-> {:values (values-for parsed name topics checks reference-config)
                        :warnings (warnings-for config frontmatter files name topics checks lookups)
                        :assets (assets-for checks)}
                 reference-config
                 (assoc :references (or (:references (:references-check checks))
                                        {(:value-key reference-config) []
                                         (:ids-key reference-config) []})))
               nil])))))
