(ns galt.learn.domain.use-cases.import-package-test
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [galt.learn.domain.use-cases.import-package :as import-package])
  (:import (java.io File)
           (java.nio.file Files)
           (java.nio.file Path)))

(def ^:private upload-config
  {:image-max-bytes (* 25 1024 1024)
   :video-max-bytes (* 100 1024 1024)})

(defn- ->bytes
  [content]
  (.getBytes (str content) "UTF-8"))

(defn- file
  ([content]
   (file content {}))
  ([content overrides]
   (let [bs (->bytes content)]
     (merge {:bytes bs :size (alength bs)} overrides))))

(defn- package
  [name files]
  {:name name
   :files (into {}
                (map (fn [[path content]]
                       [path (if (map? content) content (file content))]))
                files)})

(defn- readme
  ([frontmatter]
   (readme frontmatter "## Body\n\nHello."))
  ([frontmatter body]
   (str "---\n" frontmatter "\n---\n" body)))

(defn- valid-files
  ([] (valid-files {}))
  ([overrides]
   (merge {"README.md" (readme "title: Sound Money\nsummary: Why scarcity matters.\ntopics: [bitcoin]\nthumbnail: assets/thumb.png")
           "assets/thumb.png" (file "png-bytes" {:content-type "image/png"})}
          overrides)))

(defn- validate
  ([package] (validate package :lesson {}))
  ([package kind] (validate package kind {}))
  ([package kind lookups]
   (import-package/validate-package
    package kind
    (merge {:upload-config upload-config
            :existing-topics #{"bitcoin"}}
           lookups))))

(defn- error-text
  [result]
  (str/join "\n" (:errors result)))

(defn- warning-text
  [result]
  (str/join "\n" (:warnings result)))

(defn- file-package
  [root]
  (let [base (.toPath ^File (io/file root))
        files (->> (file-seq (io/file root))
                   (filter #(.isFile ^File %))
                   (map (fn [^File f]
                          [(str (.relativize base (.toPath f))) (file (slurp f))]))
                   (into {}))]
    {:name (.getName ^File (io/file root))
     :files (into {}
                  (map (fn [[path content]]
                         [(str/replace path File/separator "/") content]))
                  files)}))

(deftest bundled-lesson-example-validates
  (let [result (validate (file-package "resources/learn-examples/lessons/non-aggression-principle")
                         :lesson
                         {:existing-topics #{"bitcoin" "libertarianism"}})]
    (is (empty? (:errors result)))
    (is (= "Non-Aggression Principle" (get-in result [:values :title])))
    (is (= "non-aggression-principle" (get-in result [:values :slug])))
    (is (= ["bitcoin" "libertarianism"] (get-in result [:values :topics])))
    (is (= "assets/thumbnail.jpg" (get-in result [:assets :thumbnail :path])))
    (is (str/starts-with? (get-in result [:values :content]) "## Introduction"))
    (is (str/includes? (get-in result [:values :content])
                       "![Logical derivation of the Non-Aggression Principle from self-ownership and property rights](assets/logical-foundations.jpg)"))
    (is (some #(str/includes? % "video") (:warnings result)))
    (is (some #(str/includes? % "quiz") (:warnings result)))
    (is (some #(str/includes? % "assets/video.mp4") (:warnings result)))))

(deftest valid-package-returns-values-and-asset
  (let [result (validate (package "sound-money" (valid-files)))]
    (is (empty? (:errors result)))
    (is (empty? (:warnings result)))
    (is (= {:title "Sound Money"
            :slug "sound-money"
            :summary "Why scarcity matters."
            :topics ["bitcoin"]
            :content "## Body\n\nHello."}
           (:values result)))
    (is (= {:thumbnail {:path "assets/thumb.png"
                        :content-type "image/png"
                        :size 9}}
           (:assets result)))))

(deftest missing-readme-is-blocking
  (let [result (validate (package "sound-money" {"notes.txt" (file "hello")}))]
    (is (some #(str/includes? % "README.md is missing") (:errors result)))
    (is (some #(str/includes? % "Add README.md") (:errors result)))))

(deftest broken-frontmatter-is-blocking
  (doseq [[label readme-content]
          [["no delimiters" "title: Hi"]
           ["unclosed" "---\ntitle: Hi\n## Body"]
           ["invalid yaml" (readme "title: [unclosed")]
           ["not a map" (readme "- just\n- a list")]]]
    (testing label
      (let [result (validate (package "sound-money" {"README.md" (file readme-content)}))]
        (is (some #(str/includes? % "frontmatter") (:errors result)) label)))))

(deftest required-fields-are-checked-together
  (let [result (validate (package "Bad Name" {"README.md" (file (readme "thumbnail: nope.txt"))}))
        errors (error-text result)]
    (is (str/includes? errors "Folder name") errors)
    (is (str/includes? errors "title") errors)
    (is (str/includes? errors "summary") errors)
    (is (str/includes? errors "topics") errors)
    (is (str/includes? errors "thumbnail") errors)))

(deftest field-types-and-lengths-are-validated
  (doseq [[label frontmatter expected]
          [["blank title" "title: '  '\nsummary: S\ntopics: []\nthumbnail: thumb.png" "title"]
           ["numeric title" "title: 42\nsummary: S\ntopics: []\nthumbnail: thumb.png" "title"]
           ["overlong title" (str "title: " (apply str (repeat 121 "a"))
                                  "\nsummary: S\ntopics: []\nthumbnail: thumb.png") "120"]
           ["blank summary" "title: T\nsummary: ''\ntopics: []\nthumbnail: thumb.png" "summary"]
           ["overlong summary" (str "title: T\nsummary: " (apply str (repeat 321 "a"))
                                   "\ntopics: []\nthumbnail: thumb.png") "320"]
           ["string topics" "title: T\nsummary: S\ntopics: bitcoin\nthumbnail: thumb.png" "topics"]
           ["too many topics" (str "title: T\nsummary: S\ntopics: ["
                                   (str/join ", " (map #(str "t" %) (range 13)))
                                   "]\nthumbnail: thumb.png") "12"]
           ["too long topic" (str "title: T\nsummary: S\ntopics: [" (apply str (repeat 31 "a"))
                                  "]\nthumbnail: thumb.png") "30"]]]
    (testing label
      (let [result (validate (package "sound-money"
                                      (valid-files {"README.md" (file (readme frontmatter))})))
            errors (error-text result)]
        (is (str/includes? errors expected) errors)))))

(deftest topics-are-normalized
  (let [result (validate (package "sound-money"
                                  (valid-files
                                   {"README.md" (file (readme "title: T\nsummary: S\ntopics: [Sound Money,  PRAXEOLOGY, sound money]\nthumbnail: assets/thumb.png"))})))]
    (is (empty? (:errors result)))
    (is (= ["sound money" "praxeology"] (get-in result [:values :topics])))))

(deftest thumbnail-path-and-file-checks
  (doseq [[label files expected]
          [["missing file"
            {"README.md" (file (readme "title: T\nsummary: S\ntopics: []\nthumbnail: assets/missing.png"))}
            "not found"]
           ["unsupported type"
            {"README.md" (file (readme "title: T\nsummary: S\ntopics: []\nthumbnail: notes.txt"))
             "notes.txt" (file "text")}
            "supported image"]
           ["oversized image"
            {"README.md" (file (readme "title: T\nsummary: S\ntopics: []\nthumbnail: thumb.png"))
             "thumb.png" (file "x" {:size (inc (* 25 1024 1024))})}
            "too large"]
           ["parent escape"
            {"README.md" (file (readme "title: T\nsummary: S\ntopics: []\nthumbnail: ../outside.png"))}
            "escapes the package"]
           ["absolute path"
            {"README.md" (file (readme "title: T\nsummary: S\ntopics: []\nthumbnail: /etc/passwd.png"))}
            "relative"]
           ["absolute url"
            {"README.md" (file (readme "title: T\nsummary: S\ntopics: []\nthumbnail: https://example.com/a.png"))}
            "not a URL"]]]
    (testing label
      (let [result (validate (package "sound-money" (merge {"README.md" (file (readme "title: T\nsummary: S\ntopics: []\nthumbnail: thumb.png"))} files)))]
        (is (str/includes? (error-text result) expected))))))

(deftest folder-name-must-be-a-valid-slug
  (is (str/includes? (error-text (validate (package "Not A Slug" (valid-files)))) "Rename the folder"))
  (is (str/includes? (error-text (validate (package "admin" (valid-files)))) "reserved")))

(deftest package-file-paths-cannot-escape
  (let [result (validate (package "sound-money"
                                  (valid-files {"../secret.txt" (file "secret")})))]
    (is (some #(str/includes? % "escapes the package") (:errors result)))))

(deftest package-limits-are-blocking
  (let [too-many (into (valid-files)
                       (map (fn [i] [(str "extra-" i ".txt") (file "x")]))
                       (range 200))
        too-large (valid-files {"assets/thumb.png" (file "x" {:size (* 150 1024 1024)})})]
    (is (str/includes? (error-text (validate (package "sound-money" too-many))) "200"))
    (is (str/includes? (error-text (validate (package "sound-money" too-large))) "150 MB"))))

(deftest extra-files-and-unknown-keys-warn
  (let [result (validate (package "sound-money"
                                  (valid-files
                                   {"README.md" (file (readme "title: T\nsummary: S\ntopics: [bitcoin]\nthumbnail: assets/thumb.png\nreward: 50\nfree: true"))
                                    "notes/source.txt" (file "note")})))
        warnings (warning-text result)]
    (is (empty? (:errors result)))
    (is (str/includes? warnings "reward"))
    (is (str/includes? warnings "free"))
    (is (str/includes? warnings "notes/source.txt"))))

(deftest other-kind-keys-block-with-kind-advice
  (let [module-result (validate (package "sound-money"
                                         (valid-files
                                          {"README.md" (file (readme "title: T\nsummary: S\ntopics: []\nthumbnail: assets/thumb.png\nlessons: []"))})))
        curriculum-result (validate (package "sound-money"
                                             (valid-files
                                              {"README.md" (file (readme "title: T\nsummary: S\ntopics: []\nthumbnail: assets/thumb.png\nmodules: []"))})))]
    (is (str/includes? (error-text module-result) "Module"))
    (is (str/includes? (error-text curriculum-result) "Curriculum"))))

(deftest slug-and-topic-warnings-never-block
  (let [result (validate (package "sound-money" (valid-files))
                         :lesson
                         {:existing-topics #{"bitcoin" "libertarianism"}
                          :slug-taken-by {:title "Other Lesson"}})
        result2 (validate (package "sound-money" (valid-files))
                          :lesson
                          {:existing-topics #{"bitcoin"}
                           :find-existing-topics (fn [_] #{"bitcoin"})})]
    (is (empty? (:errors result)))
    (is (str/includes? (warning-text result) "Other Lesson"))
    (is (empty? (:warnings result2))))
  (let [result (validate (package "sound-money" (valid-files))
                         :lesson
                         {:existing-topics #{} })]
    (is (empty? (:errors result)))
    (is (str/includes? (warning-text result) "bitcoin"))
    (is (str/includes? (warning-text result) "catalogue"))))
