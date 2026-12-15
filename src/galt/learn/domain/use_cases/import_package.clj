(ns galt.learn.domain.use-cases.import-package
  (:require
    [clj-yaml.core :as yaml]
    [clojure.string :as str]
    [galt.learn.domain.slug :as slug]
    [galt.learn.domain.topics :as topics]
    [nextjournal.markdown :as md])
  (:import (java.net URLDecoder)))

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

(def ^:private video-content-types
  {"mp4" "video/mp4"
   "webm" "video/webm"})

(def ^:private known-lesson-keys #{"title" "summary" "topics" "thumbnail" "video"})
(def ^:private other-kind-keys #{"lessons" "modules"})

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

(defn- asset-extension
  [path]
  (some-> path (str/split #"\.") last str/lower-case))

(defn- describe-asset-file
  [raw files upload-config
   {:keys [content-types max-bytes-key supported kind limit-mb path-hint error-prefix subject field]}]
  (let [{:keys [path error]} (normalize-package-path (str/trim raw))]
    (if error
      {:error (str error-prefix " " error ": " raw ". " path-hint)}
      (let [file (get files path)
            ext (asset-extension path)]
        (cond
          (nil? file)
          {:path path
           :error (str (subject path) " was not found in the package. Add the file or fix the " field " path.")}

          (nil? (get content-types ext))
          {:path path
           :error (str (subject path) " must be a supported " supported
                       ". Convert it or choose a " kind " file.")}

          (> (file-size file) (get upload-config max-bytes-key))
          {:path path
           :error (str (subject path) " is too large. Use a " kind " under " limit-mb " MB.")}

          :else
          {:path path
           :asset {:path path
                   :content-type (get content-types ext)
                   :size (file-size file)}})))))

(defn- image-asset-options
  [error-prefix subject field]
  {:content-types image-content-types
   :max-bytes-key :image-max-bytes
   :supported "image (JPEG, PNG, WebP, AVIF or GIF)"
   :kind "image"
   :limit-mb 25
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
         {:content-types video-content-types
          :max-bytes-key :video-max-bytes
          :supported "video (MP4 or WebM)"
          :kind "video"
          :limit-mb 100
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
        kind-errors (if (= kind :lesson)
                      []
                      ["The selected content type is not supported yet. Choose Lesson and upload the package again."])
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
              video-check (video-field frontmatter files upload-config)
              image-checks (markdown-images-check (:body parsed) files upload-config)
              kind-mismatch-errors (cond-> []
                                     (contains? frontmatter "lessons")
                                     (conj "README.md looks like a Module package (it has a \"lessons\" field). Choose Module or remove the lessons field.")

                                     (contains? frontmatter "modules")
                                     (conj "README.md looks like a Curriculum package (it has a \"modules\" field). Choose Curriculum or remove the modules field."))
              field-errors (vec (concat
                                 (keep :error [title-check summary-check topics-check
                                               thumbnail-check video-check])
                                 (:errors image-checks)))
              errors (vec (concat name-errors package-errors kind-errors kind-mismatch-errors field-errors))
              topics (or (:topics topics-check) [])
              values {:title (or (:value title-check) "")
                      :slug (or name "")
                      :summary (or (:value summary-check) "")
                      :topics topics
                      :content (:body parsed)}
              unknown-key-warnings (->> (keys frontmatter)
                                        (remove known-lesson-keys)
                                        (remove other-kind-keys)
                                        sort
                                        (mapv (fn [key]
                                                (str "README.md: unknown frontmatter field \"" key "\" was ignored."))))
              extra-warnings (extra-files-warnings
                              files
                              (concat [(:path thumbnail-check) (:path video-check)]
                                      (:paths image-checks)))
              existing-topics (existing-topics-set lookups topics)
              warnings (into (vec (concat unknown-key-warnings
                                          extra-warnings
                                          (topic-warnings existing-topics topics)
                                          (slug-warning name (:slug-taken-by lookups))))
                             nil)
              assets (cond-> {}
                       (:asset thumbnail-check) (assoc :thumbnail (:asset thumbnail-check))
                       (:asset video-check) (assoc :video (:asset video-check))
                       (seq (:assets image-checks)) (assoc :markdown-images (:assets image-checks)))]
          {:ok? (empty? errors)
           :errors errors
           :warnings warnings
           :values values
           :assets assets})))))
