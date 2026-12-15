(ns galt.learn.domain.use-cases.import-package
  (:require
    [clj-yaml.core :as yaml]
    [clojure.string :as str]
    [galt.learn.domain.slug :as slug]
    [galt.learn.domain.topics :as topics]))

(def max-package-bytes (* 150 1024 1024))
(def max-package-files 200)

(def ^:private default-upload-config
  {:image-max-bytes (* 25 1024 1024)
   :video-max-bytes (* 100 1024 1024)})

(def ^:private image-content-types
  {"jpg" "image/jpeg"
   "jpeg" "image/jpeg"
   "png" "image/png"
   "webp" "image/webp"
   "avif" "image/avif"
   "gif" "image/gif"})

(def ^:private common-known-keys #{"title" "summary" "topics" "thumbnail"})

(def ^:private kind-known-keys
  {:lesson common-known-keys
   :module (conj common-known-keys "lessons")})

(def ^:private kind-mismatch-keys
  {:lesson [["lessons" :module] ["modules" :curriculum]]
   :module [["video" :lesson] ["quiz" :lesson] ["modules" :curriculum]]})

(def ^:private kind-labels
  {:lesson "Lesson"
   :module "Module"
   :curriculum "Curriculum"})

(def ^:private supported-kinds #{:lesson :module})

(defn- file-size
  [{:keys [bytes size content]}]
  (long (or size
            (when bytes (alength ^bytes bytes))
            (when (string? content) (count (.getBytes ^String content "UTF-8")))
            0)))

(defn- file-bytes
  [{:keys [bytes content]}]
  (cond
    bytes bytes
    (string? content) (.getBytes ^String content "UTF-8")
    :else nil))

(defn- readme-string
  [readme]
  (when readme
    (when-let [bs (file-bytes readme)]
      (String. ^bytes bs "UTF-8"))))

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

(defn- normalize-package-path
  [raw]
  (cond
    (str/blank? raw)
    {:error "must not be blank"}

    (re-find #"^[A-Za-z][A-Za-z0-9+.-]*:" raw)
    {:error "must be a package-relative file path, not a URL"}

    (str/starts-with? raw "/")
    {:error "must be a relative path without a leading slash"}

    (str/includes? raw "\\")
    {:error "must use forward slashes"}

    :else
    (let [{:keys [segments escape?]}
          (reduce (fn [{:keys [segments escape?] :as acc} seg]
                    (cond
                      (or (= seg "") (= seg ".")) acc
                      (= seg "..") (if (seq segments)
                                     (update acc :segments pop)
                                     (assoc acc :escape? true))
                      :else (update acc :segments conj seg)))
                  {:segments [] :escape? false}
                  (str/split raw #"/"))]
      (cond
        escape? {:error "escapes the package"}
        (empty? segments) {:error "does not name a file"}
        :else {:path (str/join "/" segments)}))))

(defn- unsafe-file-path?
  [path]
  (or (str/blank? path)
      (str/starts-with? path "/")
      (str/includes? path "\\")
      (boolean (re-find #"^[A-Za-z][A-Za-z0-9+.-]*:" path))
      (some #(= ".." %) (str/split path #"/"))))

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

(defn- thumbnail-field
  [frontmatter files upload-config]
  (let [value (get frontmatter "thumbnail")]
    (cond
      (not (contains? frontmatter "thumbnail"))
      {:error "README.md is missing required field \"thumbnail\". Add the package-relative path to an image file."}

      (not (string? value))
      {:error "README.md field \"thumbnail\" must be a package-relative path to an image file."}

      :else
      (when-let [normalized (normalize-package-path (str/trim value))]
        (if-let [error (:error normalized)]
          {:error (str "README.md field \"thumbnail\" " error ": " value ". Use a path like assets/thumbnail.jpg inside the package.")}
          (let [path (:path normalized)
                file (get files path)]
            (cond
              (nil? file)
              {:path path
               :error (str "Thumbnail \"" path "\" was not found in the package. Add the file or fix the thumbnail path.")}

              (nil? (get image-content-types (some-> path (str/split #"\.") last str/lower-case)))
              {:path path
               :error (str "Thumbnail \"" path "\" must be a supported image (JPEG, PNG, WebP, AVIF or GIF). Convert it or choose an image file.")}

              (> (file-size file) (:image-max-bytes upload-config))
              {:path path
               :error (str "Thumbnail \"" path "\" is too large. Use an image under "
                           (quot (:image-max-bytes upload-config) 1048576) " MB.")}

              :else
              (let [ext (some-> path (str/split #"\.") last str/lower-case)]
                {:path path
                 :asset {:path path
                         :content-type (get image-content-types ext)
                         :size (file-size file)}}))))))))

(defn- find-lesson
  [lookups slug]
  (cond
    (fn? (:find-lesson-by-slug lookups)) ((:find-lesson-by-slug lookups) slug)
    (map? (:lessons-by-slug lookups)) (get (:lessons-by-slug lookups) slug)
    (map? (:existing-lessons lookups)) (get (:existing-lessons lookups) slug)
    :else nil))

(defn- lessons-field
  [frontmatter lookups]
  (let [value (get frontmatter "lessons")]
    (cond
      (not (contains? frontmatter "lessons"))
      {:lessons []
       :errors ["README.md is missing required field \"lessons\". Add a lessons list of Lesson Slugs, for example: lessons: []"]
       :references {:lessons [] :lesson-ids []}}

      (not (sequential? value))
      {:lessons []
       :errors ["README.md field \"lessons\" must be a list of Lesson Slugs, for example: [sound-money]."]
       :references {:lessons [] :lesson-ids []}}

      :else
      (let [entries (vec value)
            type-errors (vec
                         (keep-indexed
                          (fn [i entry]
                            (cond
                              (not (string? entry))
                              (str "README.md field \"lessons\" item " (inc i)
                                   " must be a Lesson Slug written as text. Write the Lesson Slug as a plain string.")

                              (str/blank? (str/trim entry))
                              (str "README.md field \"lessons\" item " (inc i)
                                   " is blank. Remove it or write the Lesson Slug.")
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
                                     (str "README.md field \"lessons\" lists Lesson Slug \"" slug
                                          "\" more than once. Remove the duplicate entry."))
                                   duplicates)
            unique (vec (distinct strings))
            missing (filterv #(nil? (find-lesson lookups %)) unique)
            missing-errors (mapv (fn [slug]
                                   (str "README.md field \"lessons\" references Lesson Slug \"" slug
                                        "\" that was not found. Import the Lesson first or fix the Slug."))
                                 missing)
            resolved (vec (keep (fn [slug]
                                  (when-let [lesson (find-lesson lookups slug)]
                                    (assoc lesson :slug (or (:slug lesson) slug))))
                                unique))]
        {:lessons unique
         :errors (vec (concat type-errors duplicate-errors missing-errors))
         :references {:lessons resolved
                      :lesson-ids (vec (keep :id resolved))}}))))

(defn- kind-mismatch-errors
  [kind frontmatter]
  (->> (get kind-mismatch-keys kind)
       (filter #(contains? frontmatter (first %)))
       (mapv (fn [[field other-kind]]
               (let [label (get kind-labels other-kind)]
                 (str "README.md looks like a " label " package (it has a \"" field
                      "\" field). Choose " label " or remove the " field " field."))))))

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
  (cond
    (fn? (:existing-topics lookups)) (set ((:existing-topics lookups) topics))
    (some? (:existing-topics lookups)) (set (:existing-topics lookups))
    (fn? (:find-existing-topics lookups)) (set ((:find-existing-topics lookups) topics))
    :else nil))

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
    (let [title (if (map? slug-taken-by) (:title slug-taken-by) slug-taken-by)]
      [(str "Slug \"" name "\" is already used by \"" title
            "\". Change the Slug before saving or the save will be rejected.")])))

(defn validate-package
  [{:keys [name files] :as package} kind lookups]
  (let [upload-config (merge default-upload-config (:upload-config lookups))
        path-errors (->> (keys files)
                         (filter unsafe-file-path?)
                         (sort)
                         (mapv (fn [path]
                                 (str "Package file \"" path "\" escapes the package. Rename it to a path inside the folder or remove it."))))
        name-errors (cond-> [] (slug-error name) (conj (slug-error name)))
        package-errors (into path-errors (package-level-errors package))
        kind-errors (if (contains? supported-kinds kind)
                      []
                      ["The selected content type is not supported yet. Choose Lesson or Module and upload the package again."])
        module? (= kind :module)
        readme (get files "README.md")
        readme-text (readme-string readme)
        parsed (when readme-text
                 (let [split (split-frontmatter readme-text)]
                   (if (:error split) split (parse-frontmatter split))))
        frontmatter (:frontmatter parsed)]
    (if-not parsed
      {:ok? false
       :errors (into (vec (concat name-errors package-errors kind-errors))
                     ["README.md is missing. Add README.md at the package root with YAML frontmatter and the Lesson body."])
       :warnings []
       :values {:title "" :slug (or name "") :summary "" :topics [] :content ""}
       :assets {}}
      (if (:error parsed)
        {:ok? false
         :errors (into (vec (concat name-errors package-errors kind-errors)) [(:error parsed)])
         :warnings []
         :values {:title "" :slug (or name "") :summary "" :topics [] :content ""}
         :assets {}}
        (let [title-check (string-field parsed "title" "title" 120)
              summary-check (string-field parsed "summary" "summary" 320)
              topics-check (topics-field frontmatter)
              thumbnail-check (thumbnail-field frontmatter files upload-config)
              lessons-check (when module? (lessons-field frontmatter lookups))
              mismatch-errors (kind-mismatch-errors kind frontmatter)
              field-errors (vec (concat
                                 (keep :error [title-check summary-check topics-check])
                                 (when-let [error (:error thumbnail-check)] [error])
                                 (:errors lessons-check)))
              errors (vec (concat name-errors package-errors kind-errors mismatch-errors field-errors))
              topics (or (:topics topics-check) [])
              values (cond-> {:title (or (:value title-check) "")
                              :slug (or name "")
                              :summary (or (:value summary-check) "")
                              :topics topics
                              :content (:body parsed)}
                       module? (assoc :lessons (or (:lessons lessons-check) [])))
              unknown-key-warnings (->> (keys frontmatter)
                                        (remove (get kind-known-keys kind #{}))
                                        (remove (set (map first (get kind-mismatch-keys kind))))
                                        sort
                                        (mapv (fn [key]
                                                (str "README.md: unknown frontmatter field \"" key "\" was ignored."))))
              extra-warnings (extra-files-warnings files [(:path thumbnail-check)])
              existing-topics (existing-topics-set lookups topics)
              warnings (into (vec (concat unknown-key-warnings
                                          extra-warnings
                                          (topic-warnings existing-topics topics)
                                          (slug-warning name (:slug-taken-by lookups))))
                             nil)
              assets (if-let [thumbnail (:asset thumbnail-check)]
                       {:thumbnail thumbnail}
                       {})]
          (cond-> {:ok? (empty? errors)
                   :errors errors
                   :warnings warnings
                   :values values
                   :assets assets}
            module? (assoc :references (or (:references lessons-check)
                                           {:lessons [] :lesson-ids []}))))))))
