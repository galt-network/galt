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
            :find-existing-topics (fn [_] #{"bitcoin"})}
           lookups))))

(defn- ok-data
  [result]
  (second result))

(defn- errors-of
  [result]
  (if (= :error (first result))
    (nth result 2)
    []))

(defn- frontmatter-with
  [extra]
  (str "title: Sound Money\nsummary: Why scarcity matters.\ntopics: [bitcoin]\nthumbnail: assets/thumb.png\n"
       extra))

(defn- quiz-readme
  [quiz-yaml]
  (readme (frontmatter-with quiz-yaml)))

(defn- validate-files
  [files]
  (validate (package "sound-money" (valid-files files))))

(defn- single-question
  [& lines]
  (str "quiz:\n  - " (str/join "\n    " lines) "\n"))

(defn- error-text
  [result]
  (str/join "\n" (errors-of result)))

(defn- warning-text
  [result]
  (str/join "\n" (:warnings (ok-data result))))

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
                         {:find-existing-topics (fn [_] #{"bitcoin" "libertarianism"})})]
    (is (empty? (errors-of result)))
    (is (= "Non-Aggression Principle" (get-in (ok-data result) [:values :title])))
    (is (= "non-aggression-principle" (get-in (ok-data result) [:values :slug])))
    (is (= ["bitcoin" "libertarianism"] (get-in (ok-data result) [:values :topics])))
    (is (= "assets/thumbnail.jpg" (get-in (ok-data result) [:assets :thumbnail :path])))
    (is (str/starts-with? (get-in (ok-data result) [:values :content]) "## Introduction"))
    (is (str/includes? (get-in (ok-data result) [:values :content])
                       "![Logical derivation of the Non-Aggression Principle from self-ownership and property rights](assets/logical-foundations.jpg)"))
    (is (= "assets/video.mp4" (get-in (ok-data result) [:assets :video :path])))
    (is (= "video/mp4" (get-in (ok-data result) [:assets :video :content-type])))
    (is (= #{"assets/logical-foundations.jpg" "assets/nap-peaceful-handshake.jpg"}
           (set (keys (get-in (ok-data result) [:assets :markdown-images])))))
    (is (false? (get-in (ok-data result) [:values :quiz :disabled])))
    (is (= 3 (count (get-in (ok-data result) [:values :quiz :questions]))))
    (is (empty? (:warnings (ok-data result))))))

(deftest valid-package-returns-values-and-asset
  (let [result (validate (package "sound-money" (valid-files)))]
    (is (= :ok (first result)))
    (is (nil? (nth result 2)))
    (is (empty? (errors-of result)))
    (is (empty? (:warnings (ok-data result))))
    (is (= {:title "Sound Money"
            :slug "sound-money"
            :summary "Why scarcity matters."
            :topics ["bitcoin"]
            :content "## Body\n\nHello."}
           (:values (ok-data result))))
    (is (= {:thumbnail {:path "assets/thumb.png"
                        :content-type "image/png"
                        :size 9}}
           (:assets (ok-data result))))))

(deftest video-and-markdown-images-are-validated-and-resolved
  (let [body (str "![Local](assets/photo.png)\n\n"
                  "[ref]: assets/deep/ref%20image.png\n![Ref][ref]\n\n"
                  "![Remote](https://example.com/remote.png)\n\n"
                  "[Manual](assets/missing-manual.pdf)")
        result (validate
                (package "sound-money"
                         (merge (valid-files)
                                {"README.md" (file (readme
                                                    "title: Sound Money\nsummary: S\ntopics: [bitcoin]\nthumbnail: assets/thumb.png\nvideo: assets/intro.mp4"
                                                    body))
                                 "assets/intro.mp4" (file "video-bytes" {:content-type "video/mp4"})
                                 "assets/photo.png" (file "png-bytes" {:content-type "image/png"})
                                 "assets/deep/ref image.png" (file "ref-png" {:content-type "image/png"})})))]
    (is (empty? (errors-of result)) (error-text result))
    (is (empty? (:warnings (ok-data result))) (warning-text result))
    (is (= body (get-in (ok-data result) [:values :content])))
    (is (= {:path "assets/intro.mp4" :content-type "video/mp4" :size 11}
           (get-in (ok-data result) [:assets :video])))
    (is (= {"assets/photo.png" {:path "assets/photo.png"
                               :content-type "image/png"
                               :size 9}
            "assets/deep/ref%20image.png" {:path "assets/deep/ref image.png"
                                          :content-type "image/png"
                                          :size 7}}
           (get-in (ok-data result) [:assets :markdown-images])))))

(deftest invalid-video-is-blocking
  (doseq [[label extra-files expected]
          [["missing file"
            {}
            "not found"]
           ["escape"
            {}
            "escapes the package"]
           ["leading slash"
            {}
            "relative"]
           ["url"
            {}
            "not a URL"]
           ["unsupported type"
            {"assets/intro.avi" (file "avi")}
            "supported video"]
           ["unsupported mov extension"
            {"assets/intro.mov" (file "mov")}
            "supported video"]
           ["oversized video"
            {"assets/intro.mp4" (file "x" {:size (inc (* 100 1024 1024))})}
            "too large"]]]
    (testing label
      (let [video (case label
                    "missing file" "assets/missing.mp4"
                    "escape" "../outside.mp4"
                    "leading slash" "/assets/intro.mp4"
                    "url" "https://example.com/intro.mp4"
                    "unsupported type" "assets/intro.avi"
                    "unsupported mov extension" "assets/intro.mov"
                    "oversized video" "assets/intro.mp4")
            result (validate
                    (package "sound-money"
                             (merge (valid-files
                                     {"README.md" (file (readme
                                                         (str "title: T\nsummary: S\ntopics: [bitcoin]\nthumbnail: assets/thumb.png\nvideo: " video)))})
                                    extra-files)))]
        (is (str/includes? (error-text result) expected) (error-text result))
        (is (str/includes? (error-text result) "video") (error-text result))))))

(deftest invalid-markdown-images-are-blocking
  (doseq [[label body extra-files expected]
          [["missing file"
            "![Missing](assets/missing.png)"
            {}
            "not found"]
           ["escape"
            "![Escape](../outside.png)"
            {}
            "escapes the package"]
           ["leading slash"
            "![Absolute](/assets/photo.png)"
            {}
            "relative"]
           ["unsupported type"
            "![Notes](notes.txt)"
            {"notes.txt" (file "text")}
            "supported image"]
           ["oversized image"
            "![Big](assets/big.png)"
            {"assets/big.png" (file "x" {:size (inc (* 25 1024 1024))})}
            "too large"]
           ["reference-style missing"
            "[ref]: assets/ref.png\n![Ref][ref]"
            {}
            "not found"]]]
    (testing label
      (let [result (validate
                    (package "sound-money"
                             (merge (valid-files
                                     {"README.md" (file (readme
                                                         "title: T\nsummary: S\ntopics: [bitcoin]\nthumbnail: assets/thumb.png"
                                                         body))})
                                    extra-files)))]
        (is (str/includes? (error-text result) expected) (error-text result))
        (is (str/includes? (error-text result) "README.md markdown image")
            (error-text result))))))

(deftest absolute-http-images-and-non-image-relative-links-pass-through
  (let [result (validate
                (package "sound-money"
                         (valid-files
                          {"README.md" (file (readme
                                              "title: T\nsummary: S\ntopics: [bitcoin]\nthumbnail: assets/thumb.png"
                                              "![Remote](http://example.com/a.png)\n\n[Guide](docs/guide.pdf)"))})))]
    (is (empty? (errors-of result)) (error-text result))
    (is (empty? (get-in (ok-data result) [:assets :markdown-images])))))

(deftest missing-readme-is-blocking
  (let [result (validate (package "sound-money" {"notes.txt" (file "hello")}))]
    (is (some #(str/includes? % "README.md is missing") (errors-of result)))
    (is (some #(str/includes? % "Add README.md") (errors-of result)))))

(deftest broken-frontmatter-is-blocking
  (doseq [[label readme-content]
          [["no delimiters" "title: Hi"]
           ["unclosed" "---\ntitle: Hi\n## Body"]
           ["invalid yaml" (readme "title: [unclosed")]
           ["not a map" (readme "- just\n- a list")]]]
    (testing label
      (let [result (validate (package "sound-money" {"README.md" (file readme-content)}))]
        (is (some #(str/includes? % "frontmatter") (errors-of result)) label)))))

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
    (is (empty? (errors-of result)))
    (is (= ["sound money" "praxeology"] (get-in (ok-data result) [:values :topics])))))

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
    (is (some #(str/includes? % "escapes the package") (errors-of result)))))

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
    (is (empty? (errors-of result)))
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

(deftest inline-quiz-prefills-an-enabled-quiz
  (let [quiz-yaml (str "quiz:\n"
                       "  - question: What is sound money?\n"
                       "    answers:\n"
                       "      - Gold\n"
                       "      - Silver\n"
                       "      - Fiat\n"
                       "    correct: 0\n"
                       "  - question: Why does scarcity matter?\n"
                       "    answers: [Limited supply, Unlimited supply]\n"
                       "    correct: 0\n")
        result (validate-files {"README.md" (file (quiz-readme quiz-yaml))})]
    (is (empty? (errors-of result)) (error-text result))
    (is (= {:disabled false
            :questions [{:id nil
                         :prompt "What is sound money?"
                         :answers [{:id nil :body "Gold" :correct? true}
                                   {:id nil :body "Silver" :correct? false}
                                   {:id nil :body "Fiat" :correct? false}]}
                        {:id nil
                         :prompt "Why does scarcity matter?"
                         :answers [{:id nil :body "Limited supply" :correct? true}
                                   {:id nil :body "Unlimited supply" :correct? false}]}]}
           (get-in (ok-data result) [:values :quiz])))
    (is (not-any? #(str/includes? % "quiz") (:warnings (ok-data result))))))

(deftest quiz-file-prefills-quiz-and-is-not-an-asset-or-extra-file
  (doseq [[filename content]
          [["quiz.json" "{\"quiz\":[{\"question\":\"Q1?\",\"answers\":[\"A\",\"B\"],\"correct\":1}]}"]
           ["quiz.yaml" "quiz:\n  - question: Q1?\n    answers:\n      - A\n      - B\n    correct: 1\n"]
           ["assets/quiz.yml" "quiz:\n  - question: Q1?\n    answers:\n      - A\n      - B\n    correct: 1\n"]]]
    (testing filename
      (let [result (validate-files {"README.md" (file (quiz-readme (str "quiz: " filename)))
                                    filename (file content)})]
        (is (empty? (errors-of result)) (error-text result))
        (is (= {:disabled false
                :questions [{:id nil
                             :prompt "Q1?"
                             :answers [{:id nil :body "A" :correct? false}
                                       {:id nil :body "B" :correct? true}]}]}
               (get-in (ok-data result) [:values :quiz])))
        (is (= #{:thumbnail} (set (keys (:assets (ok-data result))))))
        (is (not-any? #(str/includes? % filename) (:warnings (ok-data result))))))))

(deftest quiz-validation-enforces-limits-and-shape
  (doseq [[label quiz-yaml expected]
          [["no questions" "quiz: []" "1 to 5 questions"]
           ["too many questions"
            (str "quiz:\n"
                 (apply str (for [i (range 6)]
                              (str "  - question: Q" i "?\n    answers: [A, B]\n    correct: 0\n"))))
            "1 to 5 questions"]
           ["question not a map" "quiz:\n  - just text\n" "must be a map"]
           ["unknown question key"
            (single-question "question: Q?" "answers: [A, B]" "correct: 0" "hint: x")
            "unknown field"]
           ["missing question"
            (single-question "answers: [A, B]" "correct: 0")
            "question"]
           ["blank question"
            (single-question "question: '  '" "answers: [A, B]" "correct: 0")
            "blank"]
           ["numeric question"
            (single-question "question: 42" "answers: [A, B]" "correct: 0")
            "text"]
           ["long question"
            (single-question (str "question: " (apply str (repeat 501 "q")))
                             "answers: [A, B]" "correct: 0")
            "500"]
           ["missing answers"
            (single-question "question: Q?" "correct: 0")
            "answers"]
           ["answers not a list"
            (single-question "question: Q?" "answers: A" "correct: 0")
            "list"]
           ["too few answers"
            (single-question "question: Q?" "answers: [A]" "correct: 0")
            "2 to 5 answers"]
           ["too many answers"
            (single-question "question: Q?" "answers: [A, B, C, D, E, F]" "correct: 0")
            "2 to 5 answers"]
           ["blank answer"
            (single-question "question: Q?" "answers: [A, '  ']" "correct: 0")
            "blank"]
           ["numeric answer"
            (single-question "question: Q?" "answers: [A, 42]" "correct: 0")
            "text"]
           ["long answer"
            (single-question "question: Q?" (str "answers: [A, " (apply str (repeat 301 "a")) "]") "correct: 0")
            "300"]
           ["missing correct"
            (single-question "question: Q?" "answers: [A, B]")
            "correct"]
           ["string correct"
            (single-question "question: Q?" "answers: [A, B]" "correct: '1'")
            "index"]
           ["multiple correct"
            (single-question "question: Q?" "answers: [A, B]" "correct: [0, 1]")
            "exactly one correct"]
           ["out of range correct"
            (single-question "question: Q?" "answers: [A, B]" "correct: 2")
            "out of range"]
           ["negative correct"
            (single-question "question: Q?" "answers: [A, B]" "correct: -1")
            "out of range"]
           ["wrong quiz type" "quiz:\n  a: b\n" "list of question maps"]]]
    (testing label
      (let [result (validate-files {"README.md" (file (quiz-readme quiz-yaml))})
            errors (error-text result)]
        (is (seq errors) errors)
        (is (str/includes? errors expected) (str label ": " errors))))))

(deftest quiz-file-errors-are-blocking
  (doseq [[label path content expected]
          [["missing file" "missing.yaml" nil "not found"]
           ["parent escape" "../quiz.yaml" nil "escapes the package"]
           ["leading slash" "/quiz.yaml" nil "relative path"]
           ["absolute url" "https://example.com/quiz.yaml" nil "not a URL"]
           ["unsupported extension" "quiz.txt" "{\"quiz\":[]}" ".json, .yaml or .yml"]
           ["malformed json" "quiz.json" "{\"quiz\":[" "not valid JSON"]
           ["malformed yaml" "quiz.yaml" "quiz: [" "not valid YAML"]
           ["not a map" "quiz.json" "[]" "map with a top-level"]
           ["missing quiz key" "quiz.json" "{\"questions\":[]}" "top-level \"quiz\""]
           ["quiz not a list" "quiz.json" "{\"quiz\":{}}" "list"]]]
    (testing label
      (let [files (cond-> {"README.md" (file (quiz-readme (str "quiz: " path)))}
                    content (assoc path (file content)))
            result (validate-files files)
            errors (error-text result)]
        (is (seq errors) errors)
        (is (str/includes? errors expected) (str label ": " errors))))))

(deftest quiz-reports-all-question-errors-together
  (let [result (validate-files
                {"README.md" (file (quiz-readme
                                    (str "quiz:\n"
                                         "  - question: ''\n    answers: [A, B]\n    correct: 5\n"
                                         "  - question: Q?\n    answers: [A]\n    correct: 0\n")))})
        errors (error-text result)]
    (is (str/includes? errors "Quiz question 1"))
    (is (str/includes? errors "Quiz question 2"))))

(deftest slug-and-topic-warnings-never-block
  (let [result (validate (package "sound-money" (valid-files))
                         :lesson
                         {:find-existing-topics (fn [_] #{"bitcoin" "libertarianism"})
                          :slug-taken-by {:title "Other Lesson"}})
        result2 (validate (package "sound-money" (valid-files))
                          :lesson
                          {:find-existing-topics (fn [_] #{"bitcoin"})})]
    (is (= :ok (first result)))
    (is (empty? (errors-of result)))
    (is (str/includes? (warning-text result) "Other Lesson"))
    (is (empty? (:warnings (ok-data result2)))))
  (let [result (validate (package "sound-money" (valid-files))
                         :lesson
                         {:find-existing-topics (fn [_] #{})})]
    (is (empty? (errors-of result)))
    (is (str/includes? (warning-text result) "bitcoin"))
    (is (str/includes? (warning-text result) "catalogue"))))

(def ^:private lesson-a-id #uuid "00000000-0000-0000-0000-00000000000a")
(def ^:private lesson-b-id #uuid "00000000-0000-0000-0000-00000000000b")
(def ^:private draft-lesson-id #uuid "00000000-0000-0000-0000-00000000000d")

(def ^:private lessons-by-slug
  {"lesson-a" {:id lesson-a-id :slug "lesson-a" :title "Lesson A"
               :publish-at (java.time.LocalDateTime/of 2026 1 1 0 0)}
   "lesson-b" {:id lesson-b-id :slug "lesson-b" :title "Lesson B"
               :publish-at (java.time.LocalDateTime/of 2026 1 2 0 0)}
   "draft-lesson" {:id draft-lesson-id :slug "draft-lesson" :title "Draft Lesson"
                   :publish-at nil}})

(defn- module-files
  ([] (module-files {}))
  ([overrides]
   (merge {"README.md" (readme (str "title: Liberalism 101\n"
                                    "summary: Core principles of liberalism.\n"
                                    "topics: [libertarianism]\n"
                                    "thumbnail: thumb.png\n"
                                    "lessons:\n"
                                    "  - lesson-b\n"
                                    "  - lesson-a"))
           "thumb.png" (file "png-bytes" {:content-type "image/png"})}
          overrides)))

(defn- validate-module
  ([package] (validate-module package lessons-by-slug))
  ([package lessons]
   (validate package :module {:find-existing-topics (fn [_] #{"libertarianism"})
                              :find-lesson-by-slug (partial get lessons)})))

(deftest bundled-module-example-validates
  (let [result (validate-module
                 (file-package "resources/learn-examples/modules/liberalism-101")
                 {"non-aggression-principle"
                  {:id #uuid "00000000-0000-0000-0000-000000000001"
                   :slug "non-aggression-principle"
                   :title "Non-Aggression Principle"
                   :publish-at nil}})]
    (is (empty? (errors-of result)))
    (is (= "Liberalism 101" (get-in (ok-data result) [:values :title])))
    (is (= "liberalism-101" (get-in (ok-data result) [:values :slug])))
    (is (= ["non-aggression-principle"] (get-in (ok-data result) [:values :lessons])))
    (is (= [#uuid "00000000-0000-0000-0000-000000000001"]
           (get-in (ok-data result) [:references :lesson-ids])))
    (is (= "thumbnail.jpg" (get-in (ok-data result) [:assets :thumbnail :path])))))

(deftest valid-module-package-preserves-reference-order
  (let [result (validate-module (package "liberalism-101" (module-files)))]
    (is (empty? (errors-of result)))
    (is (empty? (:warnings (ok-data result))))
    (is (= {:title "Liberalism 101"
            :slug "liberalism-101"
            :summary "Core principles of liberalism."
            :topics ["libertarianism"]
            :content "## Body\n\nHello."
            :lessons ["lesson-b" "lesson-a"]}
           (:values (ok-data result))))
    (is (= [lesson-b-id lesson-a-id] (get-in (ok-data result) [:references :lesson-ids])))
    (is (= ["lesson-b" "lesson-a"]
           (mapv :slug (get-in (ok-data result) [:references :lessons]))))
    (is (= {:thumbnail {:path "thumb.png"
                        :content-type "image/png"
                        :size 9}}
           (:assets (ok-data result))))))

(deftest module-requires-a-lessons-list
  (let [result (validate-module
                 (package "liberalism-101"
                          (module-files
                           {"README.md" (file (readme
                                               "title: T\nsummary: S\ntopics: []\nthumbnail: thumb.png"))}))
                 {})]
    (is (str/includes? (error-text result) "missing required field \"lessons\""))
    (is (str/includes? (error-text result) "Lesson Slugs")))
  (let [result (validate-module
                 (package "liberalism-101"
                          (module-files
                           {"README.md" (file (readme
                                               "title: T\nsummary: S\ntopics: []\nthumbnail: thumb.png\nlessons: lesson-a"))}))
                 {})]
    (is (str/includes? (error-text result) "must be a list")))
  (is (= :ok (first (validate-module
                     (package "liberalism-101"
                              (module-files
                               {"README.md" (file (readme
                                                   "title: T\nsummary: S\ntopics: []\nthumbnail: thumb.png\nlessons: []"))}))
                     {})))))

(deftest module-reference-failures-block-with-fixes
  (let [result (validate-module
                 (package "liberalism-101"
                          (module-files
                           {"README.md" (file (readme
                                               (str "title: T\nsummary: S\ntopics: []\nthumbnail: thumb.png\n"
                                                    "lessons:\n"
                                                    "  - lesson-b\n"
                                                    "  - missing-lesson\n"
                                                    "  - lesson-b\n"
                                                    "  - 42\n"
                                                    "  - ''")))}))
                 lessons-by-slug)
        errors (error-text result)]
    (is (= :error (first result)))
    (is (str/includes? errors "missing-lesson"))
    (is (str/includes? errors "Import the Lesson first"))
    (is (str/includes? errors "duplicate"))
    (is (str/includes? errors "item 4"))
    (is (str/includes? errors "Lesson Slug"))
    (is (str/includes? errors "item 5"))))

(deftest module-references-include-drafts
  (let [result (validate-module
                 (package "liberalism-101"
                          (module-files
                           {"README.md" (file (readme
                                               (str "title: T\nsummary: S\ntopics: []\nthumbnail: thumb.png\n"
                                                    "lessons:\n  - draft-lesson")))})))
        draft (get lessons-by-slug "draft-lesson")]
    (is (empty? (errors-of result)))
    (is (= ["draft-lesson"] (get-in (ok-data result) [:values :lessons])))
    (is (= [(:id draft)] (get-in (ok-data result) [:references :lesson-ids])))
    (is (nil? (get-in (ok-data result) [:references :lessons 0 :publish-at])))))

(deftest module-type-mismatch-names-the-likely-kind
  (let [lesson-like (validate-module
                      (package "liberalism-101"
                               (module-files
                                {"README.md" (file (readme
                                                    (str "title: T\nsummary: S\ntopics: []\nthumbnail: thumb.png\n"
                                                         "lessons: []\nvideo: assets/v.mp4\nquiz: []")))}))
                      {})
        curriculum-like (validate-module
                          (package "liberalism-101"
                                   (module-files
                                    {"README.md" (file (readme
                                                        (str "title: T\nsummary: S\ntopics: []\nthumbnail: thumb.png\n"
                                                             "lessons: []\nmodules: []")))}))
                          {})]
    (is (str/includes? (error-text lesson-like) "looks like a Lesson"))
    (is (str/includes? (error-text lesson-like) "video"))
    (is (str/includes? (error-text lesson-like) "quiz"))
    (is (str/includes? (error-text curriculum-like) "looks like a Curriculum"))
    (is (str/includes? (error-text curriculum-like) "modules"))))

(deftest module-unknown-keys-extra-files-and-slug-warn
  (let [result (validate
                 (package "liberalism-101"
                          (module-files
                           {"README.md" (file (readme
                                               (str "title: T\nsummary: S\ntopics: [libertarianism]\n"
                                                    "thumbnail: thumb.png\nlessons: [lesson-a]\nreward: 50\n")))
                            "notes/source.txt" (file "note")}))
                 :module
                 {:find-existing-topics (fn [_] #{"libertarianism"})
                  :find-lesson-by-slug (partial get {"lesson-a" (get lessons-by-slug "lesson-a")})
                  :slug-taken-by {:title "Existing Module"}})
        warnings (warning-text result)]
    (is (empty? (errors-of result)))
    (is (str/includes? warnings "reward"))
    (is (str/includes? warnings "notes/source.txt"))
    (is (str/includes? warnings "Existing Module"))))

(def ^:private module-a-id #uuid "00000000-0000-0000-0000-0000000000a2")
(def ^:private module-b-id #uuid "00000000-0000-0000-0000-0000000000b2")
(def ^:private draft-module-id #uuid "00000000-0000-0000-0000-0000000000d2")

(def ^:private modules-by-slug
  {"module-a" {:id module-a-id :slug "module-a" :title "Module A"
               :publish-at (java.time.LocalDateTime/of 2026 1 1 0 0)}
   "module-b" {:id module-b-id :slug "module-b" :title "Module B"
               :publish-at (java.time.LocalDateTime/of 2026 1 2 0 0)}
   "draft-module" {:id draft-module-id :slug "draft-module" :title "Draft Module"
                   :publish-at nil}})

(defn- curriculum-files
  ([] (curriculum-files {}))
  ([overrides]
   (merge {"README.md" (readme (str "title: Liberty Protocol\n"
                                    "summary: Classical liberalism and Bitcoin.\n"
                                    "topics: [libertarianism]\n"
                                    "thumbnail: thumb.png\n"
                                    "modules:\n"
                                    "  - module-b\n"
                                    "  - module-a"))
           "thumb.png" (file "png-bytes" {:content-type "image/png"})}
          overrides)))

(defn- validate-curriculum
  ([package] (validate-curriculum package modules-by-slug))
  ([package modules]
   (validate package :curriculum {:find-existing-topics (fn [_] #{"libertarianism"})
                                  :find-module-by-slug (partial get modules)})))

(deftest bundled-curriculum-example-validates
  (let [result (validate-curriculum
                 (file-package "resources/learn-examples/curricula/liberty-protocol")
                 {"liberalism-101"
                  {:id #uuid "00000000-0000-0000-0000-000000000002"
                   :slug "liberalism-101"
                   :title "Liberalism 101"
                   :publish-at nil}})]
    (is (empty? (errors-of result)) (error-text result))
    (is (= "Liberty Protocol: Classical Liberalism & Bitcoin" (get-in (ok-data result) [:values :title])))
    (is (= "liberty-protocol" (get-in (ok-data result) [:values :slug])))
    (is (= ["liberalism-101"] (get-in (ok-data result) [:values :modules])))
    (is (= [#uuid "00000000-0000-0000-0000-000000000002"]
           (get-in (ok-data result) [:references :module-ids])))
    (is (= "thumbnail.jpg" (get-in (ok-data result) [:assets :thumbnail :path])))))

(deftest valid-curriculum-package-preserves-reference-order
  (let [result (validate-curriculum (package "liberty-protocol" (curriculum-files)))]
    (is (empty? (errors-of result)) (error-text result))
    (is (empty? (:warnings (ok-data result))))
    (is (= {:title "Liberty Protocol"
            :slug "liberty-protocol"
            :summary "Classical liberalism and Bitcoin."
            :topics ["libertarianism"]
            :content "## Body\n\nHello."
            :modules ["module-b" "module-a"]}
           (:values (ok-data result))))
    (is (= [module-b-id module-a-id] (get-in (ok-data result) [:references :module-ids])))
    (is (= ["module-b" "module-a"]
           (mapv :slug (get-in (ok-data result) [:references :modules]))))
    (is (= {:thumbnail {:path "thumb.png"
                        :content-type "image/png"
                        :size 9}}
           (:assets (ok-data result))))))

(deftest curriculum-requires-a-modules-list
  (let [result (validate-curriculum
                 (package "liberty-protocol"
                          (curriculum-files
                           {"README.md" (file (readme
                                               "title: T\nsummary: S\ntopics: []\nthumbnail: thumb.png"))}))
                 {})]
    (is (str/includes? (error-text result) "missing required field \"modules\""))
    (is (str/includes? (error-text result) "Module Slugs")))
  (let [result (validate-curriculum
                 (package "liberty-protocol"
                          (curriculum-files
                           {"README.md" (file (readme
                                               "title: T\nsummary: S\ntopics: []\nthumbnail: thumb.png\nmodules: module-a"))}))
                 {})]
    (is (str/includes? (error-text result) "must be a list")))
  (is (= :ok (first (validate-curriculum
                     (package "liberty-protocol"
                              (curriculum-files
                               {"README.md" (file (readme
                                                   "title: T\nsummary: S\ntopics: []\nthumbnail: thumb.png\nmodules: []"))}))
                     {})))))

(deftest curriculum-reference-failures-block-with-fixes
  (let [result (validate-curriculum
                 (package "liberty-protocol"
                          (curriculum-files
                           {"README.md" (file (readme
                                               (str "title: T\nsummary: S\ntopics: []\nthumbnail: thumb.png\n"
                                                    "modules:\n"
                                                    "  - module-b\n"
                                                    "  - missing-module\n"
                                                    "  - module-b\n"
                                                    "  - 42\n"
                                                    "  - ''")))}))
                 modules-by-slug)
        errors (error-text result)]
    (is (= :error (first result)))
    (is (str/includes? errors "missing-module"))
    (is (str/includes? errors "Import the Module first"))
    (is (str/includes? errors "duplicate"))
    (is (str/includes? errors "item 4"))
    (is (str/includes? errors "Module Slug"))
    (is (str/includes? errors "item 5"))))

(deftest curriculum-references-include-drafts
  (let [result (validate-curriculum
                 (package "liberty-protocol"
                          (curriculum-files
                           {"README.md" (file (readme
                                               (str "title: T\nsummary: S\ntopics: []\nthumbnail: thumb.png\n"
                                                    "modules:\n  - draft-module")))})))
        draft (get modules-by-slug "draft-module")]
    (is (empty? (errors-of result)) (error-text result))
    (is (= ["draft-module"] (get-in (ok-data result) [:values :modules])))
    (is (= [(:id draft)] (get-in (ok-data result) [:references :module-ids])))
    (is (nil? (get-in (ok-data result) [:references :modules 0 :publish-at])))))

(deftest curriculum-type-mismatch-names-the-likely-kind
  (let [lesson-like (validate-curriculum
                      (package "liberty-protocol"
                               (curriculum-files
                                {"README.md" (file (readme
                                                    (str "title: T\nsummary: S\ntopics: []\nthumbnail: thumb.png\n"
                                                         "modules: []\nvideo: assets/v.mp4\nquiz: []")))}))
                      {})
        module-like (validate-curriculum
                      (package "liberty-protocol"
                               (curriculum-files
                                {"README.md" (file (readme
                                                    (str "title: T\nsummary: S\ntopics: []\nthumbnail: thumb.png\n"
                                                         "modules: []\nlessons: []")))}))
                      {})]
    (is (str/includes? (error-text lesson-like) "looks like a Lesson"))
    (is (str/includes? (error-text lesson-like) "video"))
    (is (str/includes? (error-text lesson-like) "quiz"))
    (is (str/includes? (error-text module-like) "looks like a Module"))
    (is (str/includes? (error-text module-like) "lessons"))))

(deftest curriculum-unknown-keys-extra-files-and-slug-warn
  (let [result (validate
                 (package "liberty-protocol"
                          (curriculum-files
                           {"README.md" (file (readme
                                               (str "title: T\nsummary: S\ntopics: [libertarianism]\n"
                                                    "thumbnail: thumb.png\nmodules: [module-a]\nreward: 50\n")))
                            "notes/source.txt" (file "note")}))
                 :curriculum
                 {:find-existing-topics (fn [_] #{"libertarianism"})
                  :find-module-by-slug (partial get {"module-a" (get modules-by-slug "module-a")})
                  :slug-taken-by {:title "Existing Curriculum"}})
        warnings (warning-text result)]
    (is (empty? (errors-of result)) (error-text result))
    (is (str/includes? warnings "reward"))
    (is (str/includes? warnings "notes/source.txt"))
    (is (str/includes? warnings "Existing Curriculum"))))
