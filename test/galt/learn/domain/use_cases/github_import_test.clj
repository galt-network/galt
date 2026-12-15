(ns galt.learn.domain.use-cases.github-import-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [galt.learn.domain.github-client :as github-client]
            [galt.learn.domain.use-cases.github-import :as github-import]))

(def ^:private upload-config
  {:image-max-bytes (* 25 1024 1024)
   :video-max-bytes (* 100 1024 1024)})

(defn- errors-of
  [result]
  (if (= :error (first result))
    (nth result 2)
    []))

(defn- error-text
  [result]
  (str/join "\n" (errors-of result)))

(defn- package-of
  [result]
  (second result))

(deftest parses-supported-github-folder-urls
  (doseq [[url expected]
          [["https://github.com/acme/learn/tree/main/sound-money"
            {:owner "acme" :repo "learn" :remainder "main/sound-money"}]
           ["https://github.com/acme/learn/tree/v1.0/packages/sound-money/"
            {:owner "acme" :repo "learn" :remainder "v1.0/packages/sound-money"}]
           ["https://github.com/acme/learn/tree/feature/import/packages/sound-money"
            {:owner "acme" :repo "learn" :remainder "feature/import/packages/sound-money"}]
           ["  https://github.com/acme/learn/tree/0123456789abcdef/packages/sound-money/  "
            {:owner "acme" :repo "learn" :remainder "0123456789abcdef/packages/sound-money"}]]]
    (testing url
      (let [[status parsed _] (github-import/parse-url url)]
        (is (= :ok status))
        (is (= expected (select-keys parsed [:owner :repo :remainder])))))))

(deftest rejects-unsupported-github-url-shapes
  (doseq [[label url expected]
          [["blank" "" "github.com"]
           ["repository root" "https://github.com/acme/learn" "root"]
           ["tree root" "https://github.com/acme/learn/tree/main" "root"]
           ["tree root trailing slash" "https://github.com/acme/learn/tree/main/" "root"]
           ["blob link" "https://github.com/acme/learn/blob/main/sound-money/README.md" "blob"]
           ["non-https" "http://github.com/acme/learn/tree/main/sound-money" "https"]
           ["other host" "https://gitlab.com/acme/learn/tree/main/sound-money" "github.com"]
           ["www host" "https://www.github.com/acme/learn/tree/main/sound-money" "github.com"]
           ["query string" "https://github.com/acme/learn/tree/main/sound-money?x=1" "github.com"]
           ["escape segment" "https://github.com/acme/learn/tree/main/../secret" "github.com"]
           ["double slash" "https://github.com/acme/learn/tree/main//sound-money" "github.com"]]]
    (testing label
      (let [result (github-import/parse-url url)
            errors (error-text result)]
        (is (= :error (first result)))
        (is (str/includes? (str/lower-case errors) (str/lower-case expected)) errors)
        (is (str/includes? errors github-import/accepted-form) errors)))))

(defn- readme
  [thumbnail]
  (str "---\n"
       "title: Sound Money\n"
       "summary: Why scarcity matters.\n"
       "topics: [bitcoin]\n"
       "thumbnail: " thumbnail "\n"
       "---\n"
       "## Introduction\n"))

(defn- fake-client
  [{:keys [refs files fetch-errors ref-errors]
    :or {refs {"main" "sha-main"}
         files {"sha-main" {"sound-money/README.md" (readme "assets/thumb.png")
                            "sound-money/assets/thumb.png" {:bytes (.getBytes "png-bytes" "UTF-8")
                                                            :content-type "image/png"}}}}}]
  (let [resolved (atom [])
        fetched (atom [])]
    {:client (reify github-client/GitHubClient
               (resolve-ref [_ owner repo ref]
                 (swap! resolved conj [owner repo ref])
                 (or (get ref-errors ref)
                     (if-let [sha (get refs ref)]
                       {:sha sha}
                       {:error :not-found})))
               (fetch-file [_ {:keys [sha path max-bytes]}]
                 (swap! fetched conj path)
                 (or (get fetch-errors path)
                     (let [v (get-in files [sha path])]
                       (cond
                         (nil? v) {:error :not-found}
                         (and (:size v) (> (:size v) max-bytes)) {:error :too-large}
                         :else
                         (let [bs (if (string? v)
                                    (.getBytes ^String v "UTF-8")
                                    (:bytes v))]
                           {:bytes bs
                            :size (alength ^bytes bs)
                            :content-type (when (map? v) (:content-type v))}))))))
     :resolved resolved
     :fetched fetched}))

(deftest resolves-slash-ref-and-fetches-only-readme-and-referenced-files
  (let [{:keys [client resolved fetched]}
        (fake-client
         {:refs {"feature/import" "sha-branch"}
          :files {"sha-branch" {"packages/sound-money/README.md" (readme "assets/thumb.png")
                                "packages/sound-money/assets/thumb.png" {:bytes (.getBytes "png-bytes" "UTF-8")
                                                                         :content-type "image/png"}
                                "packages/sound-money/notes/unrelated.txt" "do not fetch"}}})
        result (github-import/fetch-package
                client
                "https://github.com/acme/learn/tree/feature/import/packages/sound-money/"
                upload-config)]
    (is (empty? (errors-of result)))
    (is (= "sound-money" (get-in (package-of result) [:name])))
    (is (= #{"README.md" "assets/thumb.png"} (set (keys (get-in (package-of result) [:files])))))
    (is (= ["packages/sound-money/README.md"
            "packages/sound-money/assets/thumb.png"]
           @fetched))
    (is (= [["acme" "learn" "feature/import/packages"]
            ["acme" "learn" "feature/import"]]
           @resolved))
    (is (= "png-bytes" (String. ^bytes (get-in (package-of result) [:files "assets/thumb.png" :bytes]) "UTF-8")))))

(deftest resolves-branch-tag-slash-tag-and-commit-refs
  (doseq [[ref url] [["main" "https://github.com/acme/learn/tree/main/sound-money"]
                     ["v1.0" "https://github.com/acme/learn/tree/v1.0/sound-money"]
                     ["release/v1.0" "https://github.com/acme/learn/tree/release/v1.0/sound-money"]
                     ["0123456789abcdef" "https://github.com/acme/learn/tree/0123456789abcdef/sound-money"]]]
    (testing ref
      (let [{:keys [client fetched]} (fake-client {:refs {ref "sha-ok"}
                                                  :files {"sha-ok" {"sound-money/README.md" (readme "assets/thumb.png")
                                                                    "sound-money/assets/thumb.png" "png"}}})
            result (github-import/fetch-package client url upload-config)]
        (is (empty? (errors-of result)))
        (is (= "sound-money" (get-in (package-of result) [:name])))
        (is (= ["sound-money/README.md" "sound-money/assets/thumb.png"] @fetched))))))

(deftest invalid-url-never-calls-github
  (let [{:keys [client resolved fetched]} (fake-client {})
        result (github-import/fetch-package client "https://gitlab.com/a/b/tree/main/c" upload-config)]
    (is (= :error (first result)))
    (is (str/includes? (error-text result) github-import/accepted-form))
    (is (empty? @resolved))
    (is (empty? @fetched))))

(deftest github-failures-are-modal-errors
  (doseq [[label opts expected]
          [["inaccessible repository or ref"
            {:refs {}}
            "public"]
           ["rate limit" {:ref-errors {"main" {:error :rate-limited}}}
            "rate limit"]
           ["network failure" {:ref-errors {"main" {:error :network}}}
            "Could not reach GitHub"]
           ["missing folder or README" {:fetch-errors {"sound-money/README.md" {:error :not-found}}}
            "README.md"]]]
    (testing label
      (let [{:keys [client]} (fake-client opts)
            result (github-import/fetch-package client "https://github.com/acme/learn/tree/main/sound-money" upload-config)]
        (is (= :error (first result)))
        (is (str/includes? (str/lower-case (error-text result)) (str/lower-case expected))
            (error-text result))))))

(deftest github-fetch-limits-stop-oversized-reads
  (let [{:keys [client fetched]}
        (fake-client {:files {"sha-main" {"sound-money/README.md" (readme "assets/thumb.png")
                                          "sound-money/assets/thumb.png" {:bytes (.getBytes "x" "UTF-8")
                                                                          :size (inc (* 25 1024 1024))}}}})
        result (github-import/fetch-package client "https://github.com/acme/learn/tree/main/sound-money" upload-config)]
    (is (= :error (first result)))
    (is (str/includes? (error-text result) "25 MB"))
    (is (str/includes? (error-text result) "assets/thumb.png"))
    (is (= ["sound-money/README.md" "sound-money/assets/thumb.png"] @fetched)))
  (let [{:keys [client fetched]}
        (fake-client {:files {"sha-main" {"sound-money/README.md" {:bytes (.getBytes "x" "UTF-8")
                                                                  :size (inc (* 150 1024 1024))}}}})
        result (github-import/fetch-package client "https://github.com/acme/learn/tree/main/sound-money" upload-config)]
    (is (= :error (first result)))
    (is (str/includes? (error-text result) "150 MB"))
    (is (= ["sound-money/README.md"] @fetched))))

(deftest invalid-referenced-path-is-not-fetched
  (let [{:keys [client fetched]}
        (fake-client {:files {"sha-main" {"sound-money/README.md" (readme "../outside.png")}}})
        result (github-import/fetch-package client "https://github.com/acme/learn/tree/main/sound-money" upload-config)]
    (is (empty? (errors-of result)))
    (is (= #{"README.md"} (set (keys (get-in (package-of result) [:files])))))
    (is (= ["sound-money/README.md"] @fetched))))

(deftest unsupported-video-extension-is-not-given-the-video-cap
  (let [readme-content
        (str "---\n"
             "title: Sound Money\n"
             "summary: Why scarcity matters.\n"
             "topics: [bitcoin]\n"
             "thumbnail: assets/thumb.png\n"
             "video: assets/clip.mov\n"
             "---\n")
        {:keys [client fetched]}
        (fake-client
         {:files {"sha-main" {"sound-money/README.md" readme-content
                              "sound-money/assets/thumb.png" "png"
                              "sound-money/assets/clip.mov"
                              {:bytes (.getBytes "x" "UTF-8")
                               :size (inc (* 100 1024 1024))}}}})
        result (github-import/fetch-package
                client "https://github.com/acme/learn/tree/main/sound-money"
                upload-config)]
    (is (= :ok (first result)) (error-text result))
    (is (= #{"README.md" "assets/thumb.png" "assets/clip.mov"}
           (set (keys (get-in (package-of result) [:files])))))
    (is (= ["sound-money/README.md"
            "sound-money/assets/thumb.png"
            "sound-money/assets/clip.mov"]
           @fetched))))

(deftest fetches-video-quiz-and-markdown-image-references
  (let [readme-content
        (str "---\n"
             "title: Sound Money\n"
             "summary: Why scarcity matters.\n"
             "topics: [bitcoin]\n"
             "thumbnail: assets/thumb.png\n"
             "video: assets/clip.mp4\n"
             "quiz: quiz.yaml\n"
             "---\n"
             "Body ![pic](assets/pic.png) and [guide](assets/guide.pdf).\n")
        {:keys [client fetched]}
        (fake-client
         {:files {"sha-main" {"sound-money/README.md" readme-content
                              "sound-money/assets/thumb.png" "png"
                              "sound-money/assets/clip.mp4" "mp4"
                              "sound-money/quiz.yaml" "quiz"
                              "sound-money/assets/pic.png" "png"
                              "sound-money/assets/guide.pdf" "not an image"
                              "sound-money/notes/unrelated.txt" "unrelated"}}})
        result (github-import/fetch-package
                client "https://github.com/acme/learn/tree/main/sound-money"
                upload-config)]
    (is (empty? (errors-of result)))
    (is (= #{"README.md" "assets/thumb.png" "assets/clip.mp4" "quiz.yaml" "assets/pic.png"}
           (set (keys (get-in (package-of result) [:files])))))
    (is (= ["sound-money/README.md"
            "sound-money/assets/thumb.png"
            "sound-money/assets/clip.mp4"
            "sound-money/quiz.yaml"
            "sound-money/assets/pic.png"]
           @fetched))))
