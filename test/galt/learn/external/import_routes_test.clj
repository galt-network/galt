(ns galt.learn.external.import-routes-test
  (:require [charred.api :as charred]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [galt.core.domain.asset-repository :as asset-repo]
            [galt.core.infrastructure.web.helpers :as web-helpers]
            [galt.core.infrastructure.web.routes :as core-routes]
            [galt.learn.adapters.memory-staged-import-store :as memory-store]
            [galt.learn.domain.curriculum-repository :as curriculum-repo]
            [galt.learn.domain.github-client :as github-client]
            [galt.learn.domain.lesson-repository :as repo]
            [galt.learn.domain.module-repository :as module-repo]
            [galt.learn.domain.staged-import-store :as staged-store]
            [galt.learn.domain.topic-repository :as topic-repo]
            [galt.learn.domain.topic-suggestion-repository :as topic-suggestion-repo]
            [galt.learn.domain.use-cases.import-package :as import-package]
            [galt.learn.external.routes :as learn-routes]
            [galt.users.domain.user-repository :as ur]
            [ring.middleware.session.memory :as memory]
            [ring.middleware.session.store :as ss]
            [ring.mock.request :as mock])
  (:import (java.io ByteArrayOutputStream File)
           (java.net URLDecoder)
           (java.nio.file Files)
           (java.time Instant)
           (java.util.zip ZipEntry ZipOutputStream)))

(def ^:private admin-id #uuid "00000000-0000-0000-0000-000000000001")
(def ^:private other-admin-id #uuid "00000000-0000-0000-0000-000000000002")
(def ^:private user-id #uuid "00000000-0000-0000-0000-000000000003")
(def ^:private past (java.time.LocalDateTime/parse "2026-01-01T10:00:00"))

(defn- temp-root []
  (str (Files/createTempDirectory "galt-import-routes-test" (make-array java.nio.file.attribute.FileAttribute 0))))

(defn- readme
  [& {:keys [title summary topics thumbnail body extra-frontmatter]
      :or {title "Sound Money"
           summary "Why scarcity matters."
           topics ["bitcoin" "New Topic"]
           thumbnail "assets/deep/thumb.png"
           body "## Introduction\n\nBody text with [guide](assets/guide.pdf).\n"}}]
  (str "---\n"
       "title: " title "\n"
       "summary: " summary "\n"
       "topics: [" (str/join ", " topics) "]\n"
       "thumbnail: " thumbnail "\n"
       (or extra-frontmatter "")
       "---\n"
       body))

(defn- package-files
  [folder readme-content & [{:keys [thumbnail-bytes extra-files]
                             :or {thumbnail-bytes "png-bytes"}}]]
  (into [{:filename (str folder "/README.md") :content readme-content :content-type "text/markdown"}
         {:filename (str folder "/assets/deep/thumb.png") :content thumbnail-bytes :content-type "image/png"}]
        (map (fn [[path content]]
               {:filename (str folder "/" path) :content content :content-type "text/plain"}))
        (or extra-files {})))

(defn- fake-module-repo
  [rows opts]
  (reify module-repo/ModuleRepository
    (add-module [_ module lesson-ids]
      (let [saved (assoc module :id (or (:id module) (random-uuid))
                         :lesson-ids lesson-ids)]
        (swap! rows conj saved)
        saved))
    (find-module-by-id [_ id] (first (filter #(= id (:id %)) @rows)))
    (find-module-by-slug [_ slug]
      (or (when-let [handler (:find-module-by-slug opts)] (handler slug))
          (first (filter #(= slug (:slug %)) @rows))))
    (find-module-title-by-slug [_ slug]
      (some-> (first (filter #(= slug (:slug %)) @rows)) :title))
    (update-module [_ id attrs lesson-ids]
      (let [updated (merge (first (filter #(= id (:id %)) @rows)) attrs {:lesson-ids lesson-ids})]
        (swap! rows (fn [rs] (map #(if (= id (:id %)) updated %) rs)))
        updated))
    (delete-module [_ id] (swap! rows (fn [rs] (remove #(= id (:id %)) rs))) nil)
    (list-modules [_ _] @rows)
    (count-modules [_] (count @rows))
    (module-titles-by-lesson [_ _] {})))

(defn- fake-curriculum-repo
  [rows opts]
  (reify curriculum-repo/CurriculumRepository
    (add-curriculum [_ curriculum module-ids]
      (let [saved (assoc curriculum :id (or (:id curriculum) (random-uuid))
                         :module-ids module-ids)]
        (swap! rows conj saved)
        saved))
    (find-curriculum-by-id [_ id] (first (filter #(= id (:id %)) @rows)))
    (find-curriculum-by-slug [_ slug]
      (or (when-let [handler (:find-curriculum-by-slug opts)] (handler slug))
          (first (filter #(= slug (:slug %)) @rows))))
    (find-curriculum-title-by-slug [_ slug]
      (some-> (first (filter #(= slug (:slug %)) @rows)) :title))
    (update-curriculum [_ id attrs module-ids]
      (let [updated (merge (first (filter #(= id (:id %)) @rows)) attrs {:module-ids module-ids})]
        (swap! rows (fn [rs] (map #(if (= id (:id %)) updated %) rs)))
        updated))
    (delete-curriculum [_ id] (swap! rows (fn [rs] (remove #(= id (:id %)) rs))) nil)
    (list-curricula [_ _] @rows)
    (count-curricula [_] (count @rows))))

(defn- empty-suggestion-repo []
  (reify topic-suggestion-repo/TopicSuggestionRepository
    (list-topic-suggestions [_] [])))

(defn- fake-lesson-repo
  [rows opts]
  (reify repo/LessonRepository
    (add-lesson [_ lesson]
      (let [saved (assoc lesson :id (or (:id lesson) (random-uuid)))]
        (swap! rows conj saved)
        saved))
    (find-lesson-by-id [_ id] (first (filter #(= id (:id %)) @rows)))
    (find-lesson-by-slug [_ slug]
      (or (when-let [handler (:find-lesson-by-slug opts)] (handler slug))
          (first (filter #(= slug (:slug %)) @rows))))
    (find-lesson-title-by-slug [_ slug]
      (some-> (first (filter #(= slug (:slug %)) @rows)) :title))
    (update-lesson [_ id attrs]
      (let [updated (merge (first (filter #(= id (:id %)) @rows)) attrs)]
        (swap! rows (fn [rs] (map #(if (= id (:id %)) updated %) rs)))
        updated))
    (delete-lesson [_ id] (swap! rows (fn [rs] (remove #(= id (:id %)) rs))) nil)
    (list-lessons [_ {:keys [limit offset] :or {limit 5 offset 0}}]
      (->> @rows
           (sort-by :created-at (fn [a b] (compare b a)))
           (drop offset)
           (take limit)))
    (count-lessons [_] (count @rows))))

(defn- fake-topic-repo
  [existing]
  (reify topic-repo/TopicRepository
    (search-topics [_ _ _] [])
    (find-existing-topics [_ names] (filter (set existing) names))))

(defn- make-app
  ([] (make-app {}))
  ([{:keys [lesson-rows module-rows curriculum-rows lesson-repo-opts module-repo-opts
            curriculum-repo-opts upload-result asset-url github-client upload-config] :as _opts}]
   (let [rows (or lesson-rows (atom []))
         modules (or module-rows (atom []))
         curricula (or curriculum-rows (atom []))
         clock (atom (Instant/parse "2026-12-15T10:00:00Z"))
         store-root (temp-root)
         token-counter (atom 0)
         staged-store (memory-store/new-memory-staged-import-store
                       {:root store-root
                        :clock #(deref clock)
                        :periodic? false
                        :token-fn (fn [] (str "token-" (swap! token-counter inc)))})
         uploads (atom [])
         deleted-objects (atom [])
         deleted-assets (atom [])
         upload-asset-use-case
         (fn [command]
           (let [uploaded (-> command
                              (assoc-in [:file :content] (slurp (:tempfile (:file command))))
                              (update :file dissoc :tempfile))]
             (swap! uploads conj uploaded)
             (or (when (fn? upload-result) (upload-result uploaded))
                 upload-result
                 [:ok {:key "public/abc.png"
                       :deduplicated? false
                       :asset {:id (random-uuid)}}
                  nil])))
         deps {:galt-url "http://localhost:8081"
               :asset-url (or asset-url identity)
               :asset-key identity
               :render web-helpers/render-html
               :with-new-layout web-helpers/with-new-layout
               :user-repo (reify ur/UserRepository
                            (find-user-by-id [_ id]
                              (cond
                                (#{admin-id other-admin-id} id) {:id id :admin true}
                                (= id user-id) {:id id})))
               :lesson-repo (fake-lesson-repo rows lesson-repo-opts)
               :module-repo (fake-module-repo modules module-repo-opts)
               :curriculum-repo (fake-curriculum-repo curricula curriculum-repo-opts)
               :topic-repo (fake-topic-repo #{"bitcoin"})
               :topic-suggestion-repo (empty-suggestion-repo)
               :upload-asset-use-case upload-asset-use-case
               :staged-import-store staged-store
               :github-client github-client
               :file-storage {:delete-object (fn [key] (swap! deleted-objects conj key))}
               :asset-repo (reify asset-repo/AssetRepository
                             (delete-asset [_ id] (swap! deleted-assets conj id)))
               :upload-config (or upload-config
                                  {:image-max-bytes (* 25 1024 1024)
                                   :video-max-bytes (* 100 1024 1024)})
               :gen-uuid random-uuid}
         session-store (memory/memory-store)
         handler (core-routes/handler session-store (learn-routes/router deps)
                                      {:max-upload-bytes (* 2 1024 1024)
                                       :root-url "http://localhost:8081"
                                       :find-user-by-id (fn [id]
                                                          (cond
                                                            (#{admin-id other-admin-id} id) {:id id :admin true}
                                                            (= id user-id) {:id id}))})]
     {:handler handler
      :session-store session-store
      :store-root store-root
      :staged-store staged-store
      :clock clock
      :lesson-rows rows
      :module-rows modules
      :curriculum-rows curricula
      :uploads uploads
      :deleted-objects deleted-objects
      :deleted-assets deleted-assets
      :ids {:admin admin-id :other-admin other-admin-id :user user-id}})))

(defn- close-app!
  [{:keys [staged-store]}]
  (staged-store/close! staged-store))

(defn- with-app
  [opts f]
  (let [app (make-app opts)]
    (try
      (f app)
      (finally (close-app! app)))))

(defn- session-cookie
  [{:keys [handler session-store]} method path {:keys [session params multipart headers]
                                                :or {params {}}}]
  (let [base (mock/request method path params)
        request (cond-> base
                  session (assoc-in [:cookies "ring-session"] {:value "test-session"})
                  multipart (assoc :multipart-params multipart)
                  (seq headers) (as-> req (reduce (fn [r [k v]] (mock/header r k v)) req headers)))]
    (when session (ss/write-session session-store "test-session" session))
    (handler request)))

(defn- get-page
  [{:keys [ids] :as app} path session]
  (session-cookie app :get path {:session session}))

(defn- post-import
  [{:keys [ids] :as app} folder readme-content & [{:keys [session extra-files thumbnail-bytes kind]
                                                   :or {session {:user-id (:admin ids)}
                                                        thumbnail-bytes "png-bytes"
                                                        kind "lesson"}}]]
  (session-cookie app :post "/learn/admin/import"
                  {:session session
                   :params {:kind kind :package-name folder}
                   :multipart {"kind" kind
                               "package-name" folder
                               "package-files" (package-files folder readme-content
                                                               {:extra-files extra-files
                                                                :thumbnail-bytes thumbnail-bytes})}}))

(defn- zip-bytes
  [entries]
  (let [out (ByteArrayOutputStream.)]
    (with-open [zip (ZipOutputStream. out)]
      (doseq [[path content] entries]
        (.putNextEntry zip (ZipEntry. path))
        (.write zip (if (bytes? content)
                      content
                      (.getBytes (str content) "UTF-8")))
        (.closeEntry zip)))
    (.toByteArray out)))

(defn- zip-entries
  [folder readme-content & [{:keys [extra-files thumbnail-bytes]
                             :or {thumbnail-bytes "png-bytes"}}]]
  (into [[(str folder "/README.md") readme-content]
         [(str folder "/assets/deep/thumb.png") thumbnail-bytes]]
        (map (fn [[path content]]
               [(str folder "/" path) content]))
        (or extra-files {})))

(defn- post-zip
  [{:keys [ids] :as app} entries & [{:keys [session source]
                                    :or {session {:user-id (:admin ids)}
                                         source "zip"}}]]
  (session-cookie app :post "/learn/admin/import"
                  {:session session
                   :params {:kind "lesson" :source source}
                   :multipart {"kind" "lesson"
                               "source" source
                               "package-zip" {:filename "package.zip"
                                              :content-type "application/zip"
                                              :bytes (zip-bytes entries)}}}))

(defn- location-token
  [response]
  (when-let [location (get-in response [:headers "Location"])]
    (some-> (re-find #"import=([^&]+)" location)
            second
            (URLDecoder/decode "UTF-8"))))

(defn- stage-dirs
  [store-root]
  (-> (java.io.File. store-root)
      (.list)
      (or [])
      set))

(defn- form-signals
  [body]
  (some (fn [[_ raw]]
          (try
            (charred/read-json (-> raw
                                   (str/replace "&quot;" "\"")
                                   (str/replace "&#x27;" "'")
                                   (str/replace "&amp;" "&")))
            (catch Exception _ nil)))
        (re-seq #"data-signals=\"([^\"]*)\"" body)))

(def ^:private inline-quiz
  (str "quiz:\n"
       "  - question: What is sound money?\n"
       "    answers:\n"
       "      - Gold\n"
       "      - Silver\n"
       "    correct: 1\n"))

(def ^:private quiz-json-file
  "{\"quiz\":[{\"question\":\"What is sound money?\",\"answers\":[\"Gold\",\"Silver\"],\"correct\":1}]}")

(deftest studio-shows-import-modal-to-the-left-of-new-lesson
  (with-app {} (fn [app]
    (let [res (get-page app "/learn/admin" {:user-id (:admin (:ids app))})
          body (:body res)
          import-index (str/index-of body "Import materials")
          new-index (str/index-of body "New Lesson")]
      (is (= 200 (:status res)))
      (is (some? import-index))
      (is (some? new-index))
      (is (< import-index new-index))
      (is (str/includes? body "id=\"import-modal\""))
      (is (str/includes? body "aria-labelledby=\"import-modal-title\""))
      (is (str/includes? body "1. Content type"))
      (is (str/includes? body "2. Package folder"))
      (is (str/includes? body "webkitdirectory"))
      (is (str/includes? body "name=\"package-files\""))
      (is (str/includes? body "name=\"package-zip\""))
      (is (str/includes? body "accept=\".zip"))
      (is (str/includes? body "name=\"source\""))
      (is (str/includes? body "value=\"zip\""))
      (is (str/includes? body "ZIP file"))
      (is (str/includes? body "value=\"lesson\""))))))

(deftest import-routes-are-admin-and-same-origin-protected
  (with-app {} (fn [app]
    (let [{:keys [ids]} app]
      (doseq [session [nil {:user-id (:user ids)}]]
        (let [res (session-cookie app :post "/learn/admin/import"
                                  {:session session
                                   :params {:kind "lesson"}
                                   :multipart {"kind" "lesson"}})]
          (is (= 302 (:status res)))
          (is (str/starts-with? (get-in res [:headers "Location"]) "/login"))))
      (let [res (session-cookie app :post "/learn/admin/import"
                                {:session {:user-id (:admin ids)}
                                 :headers {"origin" "https://evil.example"}
                                 :params {:kind "lesson"}
                                 :multipart {"kind" "lesson"}})]
        (is (= 403 (:status res))))
      (let [res (session-cookie app :post "/learn/admin/import/token-1/discard"
                                {:session {:user-id (:admin ids)}
                                 :headers {"origin" "https://evil.example"}})]
        (is (= 403 (:status res))))))))

(deftest blocking-validation-stays-in-modal-with-fix-advice
  (with-app {} (fn [app]
    (let [res (post-import app "Bad Name"
                           "---\ntitle: ''\nsummary: ''\ntopics: bitcoin\nthumbnail: ../escape.png\n---\nBody\n"
                           {:extra-files {"notes.txt" "helper"}})
          body (:body res)]
      (is (= 422 (:status res)))
      (is (str/includes? body "The package could not be imported"))
      (is (str/includes? body "Folder name"))
      (is (str/includes? body "Rename the folder"))
      (is (str/includes? body "title"))
      (is (str/includes? body "summary"))
      (is (str/includes? body "topics"))
      (is (str/includes? body "thumbnail"))
      (is (str/includes? body "id=\"import-modal\""))
      (is (empty? (stage-dirs (:store-root app))))
      (is (empty? @(:lesson-rows app)))
      (is (empty? @(:uploads app)))))))

(deftest passing-import-redirects-to-prefilled-lesson-without-creating-content
  (with-app {} (fn [app]
    (let [{:keys [ids handler]} app
          res (post-import app "sound-money"
                           (readme {:extra-frontmatter "reward: 50\n"})
                           {:extra-files {"notes/source.txt" "note"}})
          location (get-in res [:headers "Location"])
          token (location-token res)
          form (get-page app location {:user-id (:admin ids)})
          form-body (:body form)
          preview-path (str "/learn/admin/import/staged/" token "/thumbnail")
          preview (get-page app preview-path {:user-id (:admin ids)})]
      (is (= 303 (:status res)))
      (is (str/starts-with? location "/learn/admin/lesson/new?import="))
      (is (string? token))
      (is (empty? @(:lesson-rows app)))
      (is (empty? @(:uploads app)))
      (is (= 200 (:status form)))
      (is (str/includes? form-body "Sound Money"))
      (is (str/includes? form-body "sound-money"))
      (is (str/includes? form-body "Why scarcity matters."))
      (is (str/includes? form-body "## Introduction"))
      (is (str/includes? form-body "Import warnings"))
      (is (str/includes? form-body "notes/source.txt"))
      (is (str/includes? form-body "reward"))
      (is (str/includes? form-body "new topic"))
      (is (str/includes? form-body (str/replace preview-path "/" "\\/")))
      (is (str/includes? form-body "name=\"import-token\""))
      (is (str/includes? form-body "Discard import"))
      (is (re-find #"name=\"reward-obj\"[^>]*value=\"0\"" form-body))
      (is (not (re-find #"name=\"is-free\"[^>]*checked" form-body)))
      (is (str/includes? form-body "publishTiming"))
      (is (str/includes? form-body "draft"))
      (is (= 200 (:status preview)))
      (is (= "png-bytes" (String. ^bytes (:body preview) "UTF-8")))
      (is (= "image/png" (get-in preview [:headers "Content-Type"])))))))

(deftest blocking-validation-reports-video-and-markdown-image-problems
  (with-app {} (fn [app]
    (let [res (post-import
               app "sound-money"
               (readme
                {:extra-frontmatter "video: assets/missing.mp4\n"
                 :body "![Missing](assets/missing.png)\n"})
               {:extra-files {"assets/not-a-video.txt" "text"}})
          body (:body res)]
      (is (= 422 (:status res)))
      (is (str/includes? body "README.md markdown image"))
      (is (str/includes? body "assets/missing.png"))
      (is (str/includes? body "Video"))
      (is (str/includes? body "assets/missing.mp4"))
      (is (empty? (stage-dirs (:store-root app))))
      (is (empty? @(:uploads app)))))))

(deftest staged-files-and-token-belong-to-the-creating-admin
  (with-app {} (fn [app]
    (let [{:keys [ids]} app
          res (post-import app "sound-money" (readme))
          token (location-token res)
          location (get-in res [:headers "Location"])
          preview-path (str "/learn/admin/import/staged/" token "/thumbnail")]
      (is (= 404 (:status (get-page app location {:user-id (:other-admin ids)}))))
      (is (= 404 (:status (get-page app preview-path {:user-id (:other-admin ids)}))))
      (is (= 302 (:status (get-page app preview-path {:user-id (:user ids)}))))
      (is (= 302 (:status (get-page app preview-path nil))))
      (is (= 303 (:status (session-cookie app :post (str "/learn/admin/import/" token "/discard")
                                         {:session {:user-id (:other-admin ids)}}))))
      (is (= 200 (:status (get-page app location {:user-id (:admin ids)}))))
      (is (= 200 (:status (get-page app preview-path {:user-id (:admin ids)}))))))))

(deftest saving-an-imported-lesson-uploads-thumbnail-and-consumes-stage
  (with-app {} (fn [app]
    (let [{:keys [ids lesson-rows uploads]} app
          res (post-import app "sound-money" (readme))
          token (location-token res)
          location (get-in res [:headers "Location"])
          staged-url (str "/learn/admin/import/staged/" token "/thumbnail")
          params {:title "Sound Money" :slug "sound-money"
                  :summary "Why scarcity matters."
                  :topics "bitcoin, new topic" :content "## Introduction\n\nBody."
                  :thumbnail-url staged-url :import-token token
                  :reward-obj "0" :publish-timing "draft"}
          save (session-cookie app :post "/learn/admin/lesson"
                               {:session {:user-id (:admin ids)} :params params})
          saved (first @lesson-rows)]
      (is (= 303 (:status save)))
      (is (str/includes? (get-in save [:headers "Location"]) "/edit?saved=1"))
      (is (= 1 (count @lesson-rows)))
      (is (= "Sound Money" (:title saved)))
      (is (= "sound-money" (:slug saved)))
      (is (= ["bitcoin" "new topic"] (:topics saved)))
      (is (= "public/abc.png" (:thumbnail-key saved)))
      (is (= 0 (:reward-obj saved)))
      (is (false? (:is-free saved)))
      (is (nil? (:publish-at saved)))
      (is (= 1 (count @uploads)))
      (is (= "png-bytes" (get-in @uploads [0 :file :content])))
      (is (= :public (get-in @uploads [0 :visibility])))
      (is (= (:admin ids) (get-in @uploads [0 :owner-user-id])))
      (is (= "thumbnail" (get-in @uploads [0 :module])))
      (is (= 404 (:status (get-page app location {:user-id (:admin ids)}))))
      (is (= 404 (:status (get-page app staged-url {:user-id (:admin ids)}))))
      (let [second-save (session-cookie app :post "/learn/admin/lesson"
                                        {:session {:user-id (:admin ids)} :params params})]
        (is (= 404 (:status second-save)))
        (is (= 1 (count @lesson-rows))))))))

(deftest saving-imported-video-and-local-images-uploads-and-stores-the-map
  (let [body (str "## Introduction\n\n"
                  "![Local](assets/deep/pic.png)\n\n"
                  "[ref]: assets/ref%20pic.png\n"
                  "![Ref][ref]\n\n"
                  "![Remote](https://example.com/remote.png)\n\n"
                  "[Guide](docs/guide.pdf)\n")
        opts {:upload-result
              (fn [upload]
                [:ok {:key (str "public/" (get-in upload [:file :filename]))
                      :deduplicated? false
                      :asset {:id (random-uuid)}}
                 nil])}]
    (with-app opts (fn [app]
      (let [{:keys [ids lesson-rows uploads]} app
            res (post-import
                 app "sound-money"
                 (readme {:extra-frontmatter "video: assets/clip.mp4\n" :body body})
                 {:extra-files {"assets/clip.mp4" "mp4-bytes"
                                "assets/deep/pic.png" "pic-bytes"
                                "assets/ref pic.png" "ref-bytes"}})
            token (location-token res)
            location (get-in res [:headers "Location"])
            form (get-page app location {:user-id (:admin ids)})
            staged-thumb (str "/learn/admin/import/staged/" token "/thumbnail")
            staged-video (str "/learn/admin/import/staged/" token "/video")
            staged-image (str "/learn/admin/import/staged/" token "/image-0")]
        (is (= 303 (:status res)))
        (is (empty? @lesson-rows))
        (is (empty? @uploads))
        (is (= 200 (:status form)))
        (is (str/includes? (:body form) (str/replace staged-video "/" "\\/")))
        (is (str/includes? (:body form) "&quot;videoMode&quot;:&quot;upload&quot;"))
        (is (= 200 (:status (get-page app staged-video {:user-id (:admin ids)}))))
        (is (= 200 (:status (get-page app staged-image {:user-id (:admin ids)}))))
        (let [save (session-cookie
                    app :post "/learn/admin/lesson"
                    {:session {:user-id (:admin ids)}
                     :params {:title "Sound Money" :slug "sound-money"
                              :summary "Why scarcity matters."
                              :topics "bitcoin, new topic" :content body
                              :thumbnail-url staged-thumb
                              :video-source staged-video
                              :import-token token
                              :reward-obj "0" :publish-timing "draft"}})
              saved (first @lesson-rows)
              preview (get-page app (str "/learn/admin/lesson/" (:id saved) "/preview")
                                {:user-id (:admin ids)})]
          (is (= 303 (:status save)))
          (is (= 1 (count @lesson-rows)))
          (is (= body (:content saved)))
          (is (= "public/thumb.png" (:thumbnail-key saved)))
          (is (= "public/clip.mp4" (:video-key saved)))
          (is (nil? (:video-url saved)))
          (is (= {"assets/deep/pic.png" "public/pic.png"
                  "assets/ref%20pic.png" "public/ref pic.png"}
                 (:markdown-images saved)))
          (is (= 4 (count @uploads)))
          (is (= #{"thumbnail" "video" "image"}
                 (set (map :module @uploads))))
          (is (every? #(= :public (:visibility %)) @uploads))
          (is (every? #(= (:admin ids) (:owner-user-id %)) @uploads))
          (is (= #{"png-bytes" "mp4-bytes" "pic-bytes" "ref-bytes"}
                 (set (map #(get-in % [:file :content]) @uploads))))
          (is (str/includes? (:body preview) "src=\"public/pic.png\""))
          (is (str/includes? (:body preview) "src=\"public/ref pic.png\""))
          (is (str/includes? (:body preview) "src=\"https://example.com/remote.png\""))
          (is (str/includes? (:body preview) "href=\"docs/guide.pdf\""))
          (is (not (str/includes? (:body preview) "src=\"assets/deep/pic.png\"")))
          (let [update (session-cookie
                        app :post (str "/learn/admin/lesson/" (:id saved))
                        {:session {:user-id (:admin ids)}
                         :params {:title "Sound Money Updated" :slug "sound-money"
                                  :summary "Why scarcity matters."
                                  :topics "bitcoin" :content body
                                  :reward-obj "0" :publish-timing "draft"
                                  :_method "PUT"}})
                edited (first @lesson-rows)
                preview2 (get-page app (str "/learn/admin/lesson/" (:id saved) "/preview")
                                   {:user-id (:admin ids)})]
            (is (= 303 (:status update)))
            (is (= "Sound Money Updated" (:title edited)))
            (is (= {"assets/deep/pic.png" "public/pic.png"
                    "assets/ref%20pic.png" "public/ref pic.png"}
                   (:markdown-images edited)))
            (is (str/includes? (:body preview2) "src=\"public/pic.png\"")))))))))

(deftest failed-save-after-multiple-uploads-cleans-every-new-asset
  (let [calls (atom 0)
        opts {:lesson-repo-opts
              {:find-lesson-by-slug (fn [_]
                                      (when (= 2 (swap! calls inc))
                                        {:id (random-uuid) :title "Race"}))}
              :upload-result
              (fn [upload]
                (let [filename (get-in upload [:file :filename])]
                  [:ok {:key (str "public/" filename)
                        :deduplicated? false
                        :asset {:id (random-uuid)}}
                   nil]))}]
    (with-app opts (fn [app]
      (let [{:keys [ids deleted-objects deleted-assets]} app
            body "![Pic](assets/pic.png)\n"
            res (post-import
                 app "sound-money"
                 (readme {:extra-frontmatter "video: assets/clip.mp4\n" :body body})
                 {:extra-files {"assets/clip.mp4" "mp4-bytes"
                                "assets/pic.png" "pic-bytes"}})
            token (location-token res)
            staged-thumb (str "/learn/admin/import/staged/" token "/thumbnail")
            staged-video (str "/learn/admin/import/staged/" token "/video")
            save (session-cookie
                  app :post "/learn/admin/lesson"
                  {:session {:user-id (:admin ids)}
                   :params {:title "Sound Money" :slug "sound-money"
                            :summary "Why summaries matter."
                            :topics "bitcoin" :content body
                            :thumbnail-url staged-thumb
                            :video-source staged-video
                            :import-token token
                            :reward-obj "0" :publish-timing "draft"}})]
        (is (= 422 (:status save)))
        (is (= 3 (count @deleted-objects)))
        (is (= 3 (count @deleted-assets)))
        (is (= 200 (:status (get-page app (str "/learn/admin/lesson/new?import=" token)
                                      {:user-id (:admin ids)}))))
        (is (= 200 (:status (get-page app staged-video {:user-id (:admin ids)})))))))))

(deftest save-validation-failure-keeps-stage-and-previews-retryable
  (with-app {} (fn [app]
    (let [{:keys [ids uploads lesson-rows]} app
          res (post-import app "sound-money" (readme))
          token (location-token res)
          location (get-in res [:headers "Location"])
          staged-url (str "/learn/admin/import/staged/" token "/thumbnail")
          bad-params {:title "" :slug "sound-money"
                      :summary "Why scarcity matters." :topics "bitcoin"
                      :content "Body" :thumbnail-url staged-url
                      :import-token token :reward-obj "0" :publish-timing "draft"}
          failed (session-cookie app :post "/learn/admin/lesson"
                                 {:session {:user-id (:admin ids)} :params bad-params})]
      (is (= 422 (:status failed)))
      (is (str/includes? (:body failed) "Title must be 1 to 120 characters."))
      (is (str/includes? (:body failed) "Import warnings"))
      (is (str/includes? (:body failed) "name=\"import-token\""))
      (is (empty? @uploads))
      (is (empty? @lesson-rows))
      (is (= 200 (:status (get-page app location {:user-id (:admin ids)}))))
      (is (= 200 (:status (get-page app staged-url {:user-id (:admin ids)}))))
      (let [good-params (assoc bad-params :title "Sound Money")
            saved (session-cookie app :post "/learn/admin/lesson"
                                  {:session {:user-id (:admin ids)} :params good-params})]
        (is (= 303 (:status saved)))
        (is (= 1 (count @lesson-rows))))))))

(deftest failed-save-after-upload-removes-new-asset-and-keeps-stage
  (let [calls (atom 0)
        opts {:lesson-repo-opts
              {:find-lesson-by-slug (fn [_]
                                      (when (= 2 (swap! calls inc))
                                        {:id (random-uuid) :title "Race"}))}
              :upload-result [:ok {:key "public/new.png"
                                   :deduplicated? false
                                   :asset {:id #uuid "00000000-0000-0000-0000-000000000099"}}
                              nil]}]
    (with-app opts (fn [app]
      (let [{:keys [ids deleted-objects deleted-assets]} app
            res (post-import app "sound-money" (readme))
            token (location-token res)
            staged-url (str "/learn/admin/import/staged/" token "/thumbnail")
            save (session-cookie app :post "/learn/admin/lesson"
                                 {:session {:user-id (:admin ids)}
                                  :params {:title "Sound Money" :slug "sound-money"
                                           :summary "Why summaries matter."
                                           :topics "bitcoin" :content "Body"
                                           :thumbnail-url staged-url :import-token token
                                           :reward-obj "0" :publish-timing "draft"}})]
        (is (= 422 (:status save)))
        (is (= ["public/new.png"] @deleted-objects))
        (is (= [#uuid "00000000-0000-0000-0000-000000000099"] @deleted-assets))
        (is (= 200 (:status (get-page app (str "/learn/admin/lesson/new?import=" token)
                                      {:user-id (:admin ids)}))))
        (is (= 200 (:status (get-page app staged-url {:user-id (:admin ids)})))))))))

(deftest discard-purges-stage-and-returns-to-studio
  (with-app {} (fn [app]
    (let [{:keys [ids]} app
          res (post-import app "sound-money" (readme))
          token (location-token res)
          location (get-in res [:headers "Location"])
          discard (session-cookie app :post (str "/learn/admin/import/" token "/discard")
                                  {:session {:user-id (:admin ids)}})]
      (is (= 303 (:status discard)))
      (is (= "/learn/admin" (get-in discard [:headers "Location"])))
      (is (= 404 (:status (get-page app location {:user-id (:admin ids)}))))
      (is (empty? (stage-dirs (:store-root app))))))))

(deftest expired-import-is-rejected-and-purged
  (with-app {} (fn [app]
    (let [{:keys [ids clock]} app
          res (post-import app "sound-money" (readme))
          token (location-token res)
          location (get-in res [:headers "Location"])
          preview-path (str "/learn/admin/import/staged/" token "/thumbnail")]
      (is (seq (stage-dirs (:store-root app))))
      (reset! clock (Instant/parse "2026-12-15T11:00:01Z"))
      (is (= 404 (:status (get-page app location {:user-id (:admin ids)}))))
      (is (= 404 (:status (get-page app preview-path {:user-id (:admin ids)}))))
      (is (empty? (stage-dirs (:store-root app))))))))

(deftest existing-slug-is-a-warning-and-save-still-validates-uniqueness
  (let [rows (atom [{:id (random-uuid)
                     :title "Existing Lesson"
                     :slug "sound-money"
                     :summary "Old"
                     :topics []
                     :content ""
                     :reward-obj 0
                     :created-at past}])]
    (with-app {:lesson-rows rows} (fn [app]
      (let [{:keys [ids]} app
            res (post-import app "sound-money" (readme))
            token (location-token res)
            location (get-in res [:headers "Location"])
            form (get-page app location {:user-id (:admin ids)})
            staged-url (str "/learn/admin/import/staged/" token "/thumbnail")
            unchanged (session-cookie app :post "/learn/admin/lesson"
                                      {:session {:user-id (:admin ids)}
                                       :params {:title "Sound Money" :slug "sound-money"
                                                :summary "Why scarcity matters."
                                                :topics "bitcoin" :content "Body"
                                                :thumbnail-url staged-url :import-token token
                                                :reward-obj "0" :publish-timing "draft"}})
            renamed (session-cookie app :post "/learn/admin/lesson"
                                    {:session {:user-id (:admin ids)}
                                     :params {:title "Sound Money" :slug "sound-money-2"
                                              :summary "Why scarcity matters."
                                              :topics "bitcoin" :content "Body"
                                              :thumbnail-url staged-url :import-token token
                                              :reward-obj "0" :publish-timing "draft"}})]
        (is (= 303 (:status res)))
        (is (= 200 (:status form)))
        (is (str/includes? (:body form) "Existing Lesson"))
        (is (str/includes? (:body form) "already used"))
        (is (= 422 (:status unchanged)))
        (is (str/includes? (:body unchanged) "already used by Existing Lesson"))
        (is (= 303 (:status renamed)))
        (is (= "sound-money-2" (:slug (last @rows)))))))))

(deftest passing-zip-import-redirects-to-prefilled-lesson-without-creating-content
  (with-app {} (fn [app]
    (let [{:keys [ids]} app
          res (post-zip app (zip-entries "sound-money"
                                         (readme {:extra-frontmatter "reward: 50\n"})
                                         {:extra-files {"notes/source.txt" "note"}}))
          location (get-in res [:headers "Location"])
          token (location-token res)
          form (get-page app location {:user-id (:admin ids)})
          form-body (:body form)
          preview-path (str "/learn/admin/import/staged/" token "/thumbnail")
          preview (get-page app preview-path {:user-id (:admin ids)})]
      (is (= 303 (:status res)))
      (is (str/starts-with? location "/learn/admin/lesson/new?import="))
      (is (string? token))
      (is (empty? @(:lesson-rows app)))
      (is (empty? @(:uploads app)))
      (is (= 200 (:status form)))
      (is (str/includes? form-body "Sound Money"))
      (is (str/includes? form-body "sound-money"))
      (is (str/includes? form-body "Why scarcity matters."))
      (is (str/includes? form-body "## Introduction"))
      (is (str/includes? form-body "Import warnings"))
      (is (str/includes? form-body "notes/source.txt"))
      (is (str/includes? form-body "reward"))
      (is (str/includes? form-body "name=\"import-token\""))
      (is (str/includes? form-body "Discard import"))
      (is (= 200 (:status preview)))
      (is (= "png-bytes" (String. ^bytes (:body preview) "UTF-8")))
      (is (= "image/png" (get-in preview [:headers "Content-Type"])))))))

(deftest zip-import-save-retry-and-discard-match-folder-flow
  (with-app {} (fn [app]
    (let [{:keys [ids lesson-rows uploads]} app
          res (post-zip app (zip-entries "sound-money" (readme)))
          token (location-token res)
          staged-url (str "/learn/admin/import/staged/" token "/thumbnail")
          params {:title "Sound Money" :slug "sound-money"
                  :summary "Why scarcity matters."
                  :topics "bitcoin" :content "## Introduction\n\nBody."
                  :thumbnail-url staged-url :import-token token
                  :reward-obj "0" :publish-timing "draft"}
          failed (session-cookie app :post "/learn/admin/lesson"
                                 {:session {:user-id (:admin ids)}
                                  :params (assoc params :title "")})]
      (is (= 422 (:status failed)))
      (is (= 200 (:status (get-page app staged-url {:user-id (:admin ids)}))))
      (let [saved (session-cookie app :post "/learn/admin/lesson"
                                  {:session {:user-id (:admin ids)} :params params})]
        (is (= 303 (:status saved)))
        (is (= 1 (count @lesson-rows)))
        (is (= "public/abc.png" (:thumbnail-key (first @lesson-rows))))
        (is (= 1 (count @uploads)))
        (is (= "png-bytes" (get-in @uploads [0 :file :content])))
        (is (= 404 (:status (get-page app staged-url {:user-id (:admin ids)})))))
      (let [discard-res (post-zip app (zip-entries "other-package" (readme)))
            discard-token (location-token discard-res)
            discard (session-cookie app :post (str "/learn/admin/import/" discard-token "/discard")
                                    {:session {:user-id (:admin ids)}})]
        (is (= 303 (:status discard)))
        (is (= "/learn/admin" (get-in discard [:headers "Location"])))
        (is (= 404 (:status (get-page app (str "/learn/admin/lesson/new?import=" discard-token)
                                      {:user-id (:admin ids)})))))
      (is (empty? (stage-dirs (:store-root app))))))))

(deftest zip-structure-errors-and-archive-attacks-stay-in-modal
  (with-app {} (fn [app]
    (doseq [[label entries expected]
            [["root README" {"README.md" "readme"} "zip the package folder"]
             ["multiple roots" {"sound-money/README.md" "readme"
                                "other/README.md" "readme"} "zip the package folder"]
             ["absolute path" {"/etc/passwd" "x"} "absolute path"]
             ["traversal" {"sound-money/../evil.txt" "x"} "escapes"]
             ["too many files"
              (into {"sound-money/README.md" "x"}
                    (map (fn [i] [(str "sound-money/file-" i ".txt") "x"]))
                    (range 200))
              "200"]]]
      (testing label
        (let [res (post-zip app entries)
              body (:body res)]
          (is (= 422 (:status res)))
          (is (str/includes? body "The package could not be imported"))
          (is (str/includes? body expected))
          (is (str/includes? body "id=\"import-modal\""))
          (is (empty? (stage-dirs (:store-root app))))
          (is (empty? @(:lesson-rows app)))
          (is (empty? @(:uploads app)))))))))
(def ^:private module-lesson-b-id #uuid "00000000-0000-0000-0000-0000000000b1")
(def ^:private module-lesson-a-id #uuid "00000000-0000-0000-0000-0000000000a1")

(defn- module-readme
  [& {:keys [title summary topics thumbnail lessons extra-frontmatter]
      :or {title "Liberalism 101"
           summary "Core principles of liberalism."
           topics ["libertarianism"]
           thumbnail "assets/deep/thumb.png"
           lessons ["lesson-b" "lesson-a"]}}]
  (str "---\n"
       "title: " title "\n"
       "summary: " summary "\n"
       "topics: [" (str/join ", " topics) "]\n"
       "thumbnail: " thumbnail "\n"
       (if (seq lessons)
         (str "lessons:\n" (str/join "" (map #(str "  - " % "\n") lessons)))
         "lessons: []\n")
       (or extra-frontmatter "")
       "---\n"
       "## Introduction\n\nBody.\n"))

(defn- module-lessons-fixture
  []
  [{:id module-lesson-b-id :slug "lesson-b" :title "Second Lesson"
    :summary "Summary" :topics [] :content "" :reward-obj 0
    :publish-at past :created-at (java.time.LocalDateTime/of 2026 12 1 0 0)}
   {:id module-lesson-a-id :slug "lesson-a" :title "First Lesson"
    :summary "Summary" :topics [] :content "" :reward-obj 0
    :publish-at nil :created-at (java.time.LocalDateTime/of 2026 12 2 0 0)}])

(defn- module-save-params
  [token staged-url overrides]
  (merge {:title "Liberalism 101"
          :slug "liberalism-101"
          :summary "Core principles of liberalism."
          :topics "libertarianism"
          :content "## Introduction\n\nBody."
          :thumbnail-url staged-url
          :import-token token
          :lesson-ids [(str module-lesson-a-id) (str module-lesson-b-id)]
          :lesson-order (str module-lesson-b-id "," module-lesson-a-id)}
         overrides))

(deftest import-modal-offers-module
  (with-app {} (fn [app]
    (let [body (:body (get-page app "/learn/admin" {:user-id (:admin (:ids app))}))]
      (is (str/includes? body "id=\"import-kind\""))
      (is (str/includes? body "value=\"module\""))
      (is (str/includes? body "Module"))))))

(deftest passing-module-import-prefills-form-in-frontmatter-order
  (with-app {:lesson-rows (atom (module-lessons-fixture))}
    (fn [app]
      (let [{:keys [ids]} app
            res (post-import app "liberalism-101"
                             (module-readme {:extra-frontmatter "reward: 50\n"})
                             {:kind "module" :extra-files {"notes/source.txt" "note"}})
            location (get-in res [:headers "Location"])
            token (location-token res)
            form (get-page app location {:user-id (:admin ids)})
            form-body (:body form)
            preview-path (str "/learn/admin/import/staged/" token "/thumbnail")
            preview (get-page app preview-path {:user-id (:admin ids)})
            position-of #(str/index-of form-body (str %))]
        (is (= 303 (:status res)))
        (is (str/starts-with? location "/learn/admin/module/new?import="))
        (is (string? token))
        (is (empty? @(:module-rows app)))
        (is (empty? @(:uploads app)))
        (is (= 200 (:status form)))
        (is (str/includes? form-body "Liberalism 101"))
        (is (re-find #"name=\"slug\"[^>]*value=\"liberalism-101\"" form-body))
        (is (str/includes? form-body "Core principles of liberalism."))
        (is (str/includes? form-body "## Introduction"))
        (is (str/includes? form-body "libertarianism"))
        (is (str/includes? form-body "Import warnings"))
        (is (str/includes? form-body "notes/source.txt"))
        (is (str/includes? form-body "reward"))
        (is (str/includes? form-body "not in the shared catalogue"))
        (is (str/includes? form-body (str/replace preview-path "/" "\\/")))
        (is (str/includes? form-body "name=\"import-token\""))
        (is (str/includes? form-body "Discard import"))
        (is (str/includes? form-body "Draft"))
        (is (re-find (re-pattern (str "name=\"lesson-order\"[^>]*value=\""
                                      module-lesson-b-id "," module-lesson-a-id "\""))
                     form-body))
        (is (re-find #"<input[^>]*checked=\"checked\"[^>]*name=\"lesson-ids\"[^>]*value=\"" form-body))
        (is (< (position-of module-lesson-b-id) (position-of module-lesson-a-id)))
        (is (= 200 (:status preview)))
        (is (= "png-bytes" (String. ^bytes (:body preview) "UTF-8")))
        (is (= "image/png" (get-in preview [:headers "Content-Type"])))))))

(deftest module-import-type-mismatch-stays-in-modal
  (with-app {}
    (fn [app]
      (let [lesson-like (post-import app "liberalism-101"
                                     (module-readme {:lessons []
                                                     :extra-frontmatter "video: assets/v.mp4\nquiz: []\n"})
                                     {:kind "module"})
            curriculum-like (post-import app "liberalism-101"
                                         (module-readme {:lessons []
                                                         :extra-frontmatter "modules: []\n"})
                                         {:kind "module"})]
        (is (= 422 (:status lesson-like)))
        (is (str/includes? (:body lesson-like) "looks like a Lesson"))
        (is (str/includes? (:body lesson-like) "id=\"import-modal\""))
        (is (= 422 (:status curriculum-like)))
        (is (str/includes? (:body curriculum-like) "looks like a Curriculum"))
        (is (empty? (stage-dirs (:store-root app))))
        (is (empty? @(:module-rows app)))))))

(deftest module-import-reference-failures-stay-in-modal
  (with-app {:lesson-rows (atom (module-lessons-fixture))}
    (fn [app]
      (let [res (post-import app "liberalism-101"
                             (module-readme {:lessons ["lesson-b" "missing-lesson" "lesson-b" 42]})
                             {:kind "module"})
            body (:body res)]
        (is (= 422 (:status res)))
        (is (str/includes? body "id=\"import-modal\""))
        (is (str/includes? body "missing-lesson"))
        (is (str/includes? body "Import the Lesson first"))
        (is (str/includes? body "duplicate"))
        (is (str/includes? body "item 4"))
        (is (str/includes? body "Lesson Slug"))
        (is (empty? (stage-dirs (:store-root app))))
        (is (empty? @(:module-rows app)))))))

(deftest saving-imported-module-uploads-thumbnail-and-creates-ordered-links
  (with-app {:lesson-rows (atom (module-lessons-fixture))}
    (fn [app]
      (let [{:keys [ids module-rows uploads]} app
            res (post-import app "liberalism-101" (module-readme) {:kind "module"})
            token (location-token res)
            staged-url (str "/learn/admin/import/staged/" token "/thumbnail")
            save (session-cookie app :post "/learn/admin/module"
                                 {:session {:user-id (:admin ids)}
                                  :params (module-save-params token staged-url {})})
            saved (first @module-rows)]
        (is (= 303 (:status save)))
        (is (str/starts-with? (get-in save [:headers "Location"]) "/learn/admin/module/"))
        (is (str/ends-with? (get-in save [:headers "Location"]) "/edit?saved=1"))
        (is (= 1 (count @module-rows)))
        (is (= "Liberalism 101" (:title saved)))
        (is (= "liberalism-101" (:slug saved)))
        (is (= ["libertarianism"] (:topics saved)))
        (is (= "## Introduction\n\nBody." (:content saved)))
        (is (= [module-lesson-b-id module-lesson-a-id] (:lesson-ids saved)))
        (is (= "public/abc.png" (:thumbnail-key saved)))
        (is (nil? (:publish-at saved)))
        (is (= 1 (count @uploads)))
        (is (= "png-bytes" (get-in @uploads [0 :file :content])))
        (is (= :public (get-in @uploads [0 :visibility])))
        (is (= (:admin ids) (get-in @uploads [0 :owner-user-id])))
        (is (= "thumbnail" (get-in @uploads [0 :module])))
        (is (= 404 (:status (get-page app (str "/learn/admin/module/new?import=" token)
                                      {:user-id (:admin ids)}))))
        (is (= 404 (:status (get-page app staged-url {:user-id (:admin ids)}))))
        (is (empty? (stage-dirs (:store-root app))))
        (let [second (session-cookie app :post "/learn/admin/module"
                                     {:session {:user-id (:admin ids)}
                                      :params (module-save-params token staged-url {})})]
          (is (= 404 (:status second)))
          (is (= 1 (count @module-rows))))))))

(deftest module-import-save-validation-failure-keeps-stage-and-retries
  (with-app {:lesson-rows (atom (module-lessons-fixture))}
    (fn [app]
      (let [{:keys [ids uploads module-rows]} app
            res (post-import app "liberalism-101" (module-readme) {:kind "module"})
            token (location-token res)
            location (get-in res [:headers "Location"])
            staged-url (str "/learn/admin/import/staged/" token "/thumbnail")
            bad (session-cookie app :post "/learn/admin/module"
                                {:session {:user-id (:admin ids)}
                                 :params (module-save-params token staged-url {:title ""})})]
        (is (= 422 (:status bad)))
        (is (str/includes? (:body bad) "Title must be 1 to 120 characters."))
        (is (str/includes? (:body bad) "Import warnings"))
        (is (str/includes? (:body bad) "name=\"import-token\""))
        (is (empty? @uploads))
        (is (empty? @module-rows))
        (is (= 200 (:status (get-page app location {:user-id (:admin ids)}))))
        (is (= 200 (:status (get-page app staged-url {:user-id (:admin ids)}))))
        (let [good (session-cookie app :post "/learn/admin/module"
                                   {:session {:user-id (:admin ids)}
                                    :params (module-save-params token staged-url {})})]
          (is (= 303 (:status good)))
          (is (= 1 (count @module-rows)))
          (is (= [module-lesson-b-id module-lesson-a-id] (:lesson-ids (first @module-rows)))))))))

(deftest discard-and-expiry-purge-module-stage
  (with-app {:lesson-rows (atom (module-lessons-fixture))}
    (fn [app]
      (let [{:keys [ids clock]} app
            first-res (post-import app "liberalism-101" (module-readme) {:kind "module"})
            first-token (location-token first-res)
            first-location (get-in first-res [:headers "Location"])
            discard (session-cookie app :post (str "/learn/admin/import/" first-token "/discard")
                                    {:session {:user-id (:admin ids)}})]
        (is (= 303 (:status discard)))
        (is (= "/learn/admin" (get-in discard [:headers "Location"])))
        (is (= 404 (:status (get-page app first-location {:user-id (:admin ids)}))))
        (is (empty? (stage-dirs (:store-root app))))
        (let [second-res (post-import app "liberalism-101" (module-readme) {:kind "module"})
              second-location (get-in second-res [:headers "Location"])]
          (is (= 303 (:status second-res)))
          (reset! clock (Instant/parse "2026-12-15T11:00:01Z"))
          (is (= 404 (:status (get-page app second-location {:user-id (:admin ids)}))))
          (is (empty? (stage-dirs (:store-root app)))))))))

(deftest existing-module-slug-is-a-warning-and-save-still-validates-uniqueness
  (let [modules (atom [{:id (random-uuid)
                        :title "Existing Module"
                        :slug "liberalism-101"
                        :summary "Old"
                        :topics []
                        :content ""
                        :publish-at nil
                        :created-at past}])]
    (with-app {:lesson-rows (atom (module-lessons-fixture))
               :module-rows modules}
      (fn [app]
        (let [{:keys [ids]} app
              res (post-import app "liberalism-101" (module-readme) {:kind "module"})
              token (location-token res)
              location (get-in res [:headers "Location"])
              form (get-page app location {:user-id (:admin ids)})
              staged-url (str "/learn/admin/import/staged/" token "/thumbnail")
              unchanged (session-cookie app :post "/learn/admin/module"
                                        {:session {:user-id (:admin ids)}
                                         :params (module-save-params token staged-url {})})
              renamed (session-cookie app :post "/learn/admin/module"
                                      {:session {:user-id (:admin ids)}
                                       :params (module-save-params token staged-url
                                                                   {:slug "liberalism-101-v2"})})]
          (is (= 303 (:status res)))
          (is (= 200 (:status form)))
          (is (str/includes? (:body form) "Existing Module"))
          (is (str/includes? (:body form) "already used"))
          (is (= 422 (:status unchanged)))
          (is (str/includes? (:body unchanged) "already used by Existing Module"))
          (is (= 303 (:status renamed)))
          (is (= "liberalism-101-v2" (:slug (last @modules)))))))))

(deftest module-failed-save-after-upload-removes-new-asset-and-keeps-stage
  (let [calls (atom 0)
        opts {:lesson-rows (atom (module-lessons-fixture))
              :module-repo-opts
              {:find-module-by-slug (fn [_]
                                      (when (= 2 (swap! calls inc))
                                        {:id (random-uuid) :title "Race"}))}
              :upload-result [:ok {:key "public/new.png"
                                   :deduplicated? false
                                   :asset {:id #uuid "00000000-0000-0000-0000-000000000099"}}
                              nil]}]
    (with-app opts
      (fn [app]
        (let [{:keys [ids deleted-objects deleted-assets]} app
              res (post-import app "liberalism-101" (module-readme) {:kind "module"})
              token (location-token res)
              staged-url (str "/learn/admin/import/staged/" token "/thumbnail")
              save (session-cookie app :post "/learn/admin/module"
                                   {:session {:user-id (:admin ids)}
                                    :params (module-save-params token staged-url {})})]
          (is (= 422 (:status save)))
          (is (= ["public/new.png"] @deleted-objects))
          (is (= [#uuid "00000000-0000-0000-0000-000000000099"] @deleted-assets))
          (is (= 200 (:status (get-page app (str "/learn/admin/module/new?import=" token)
                                        {:user-id (:admin ids)}))))
          (is (= 200 (:status (get-page app staged-url {:user-id (:admin ids)}))))
          (is (empty? @(:module-rows app))))))))

(defn- hidden-value
  [body field-name]
  (when-let [[_ v] (re-find (re-pattern (str "name=\"" field-name "\"[^>]*value=\"([^\"]*)\"")) body)]
    (-> v
        (str/replace "&quot;" "\"")
        (str/replace "&#x27;" "'")
        (str/replace "&amp;" "&")
        (str/replace "&apos;" "'"))))

(deftest inline-quiz-prefills-form-and-saving-creates-quiz
  (with-app {} (fn [app]
    (let [{:keys [ids lesson-rows uploads]} app
          res (post-import app "sound-money" (readme {:extra-frontmatter inline-quiz}))
          token (location-token res)
          location (get-in res [:headers "Location"])
          form (get-page app location {:user-id (:admin ids)})
          quiz-json (hidden-value (:body form) "quiz-json")
          staged-url (str "/learn/admin/import/staged/" token "/thumbnail")
          save (session-cookie app :post "/learn/admin/lesson"
                               {:session {:user-id (:admin ids)}
                                :params {:title "Sound Money" :slug "sound-money"
                                         :summary "Why scarcity matters."
                                         :topics "bitcoin, new topic"
                                         :content "## Introduction\n\nBody."
                                         :quiz-json quiz-json
                                         :thumbnail-url staged-url :import-token token
                                         :reward-obj "0" :publish-timing "draft"}})]
      (is (= 303 (:status res)))
      (is (= 200 (:status form)))
      (let [signals (form-signals (:body form))]
        (is (true? (get signals "quizEnabled")))
        (is (= [{"id" nil
                 "prompt" "What is sound money?"
                 "correctIndex" 1
                 "answers" [{"id" nil "body" "Gold"} {"id" nil "body" "Silver"}]}]
               (get signals "quizQuestions"))))
      (is (some? quiz-json))
      (is (= 303 (:status save)))
      (is (= 1 (count @lesson-rows)))
      (is (= {:disabled false
              :questions [{:id nil
                           :prompt "What is sound money?"
                           :answers [{:id nil :body "Gold" :correct? false}
                                     {:id nil :body "Silver" :correct? true}]}]}
             (:quiz (first @lesson-rows))))
      (is (= 1 (count @uploads)))))))

(deftest quiz-file-prefills-quiz-without-staging-or-uploading-metadata
  (with-app {} (fn [app]
    (let [{:keys [ids lesson-rows uploads]} app
          res (post-import app "sound-money"
                           (readme {:extra-frontmatter "quiz: assets/quiz.json\n"})
                           {:extra-files {"assets/quiz.json" quiz-json-file}})
          token (location-token res)
          location (get-in res [:headers "Location"])
          form (get-page app location {:user-id (:admin ids)})
          form-body (:body form)
          quiz-json (hidden-value form-body "quiz-json")
          staged-url (str "/learn/admin/import/staged/" token "/thumbnail")
          metadata-preview (get-page app (str "/learn/admin/import/staged/" token "/quiz.json")
                                     {:user-id (:admin ids)})
          save (session-cookie app :post "/learn/admin/lesson"
                               {:session {:user-id (:admin ids)}
                                :params {:title "Sound Money" :slug "sound-money"
                                         :summary "Why scarcity matters."
                                         :topics "bitcoin"
                                         :content "## Introduction\n\nBody."
                                         :quiz-json quiz-json
                                         :thumbnail-url staged-url :import-token token
                                         :reward-obj "0" :publish-timing "draft"}})]
      (is (= 303 (:status res)))
      (is (= 200 (:status form)))
      (let [signals (form-signals form-body)]
        (is (true? (get signals "quizEnabled")))
        (is (= "What is sound money?" (get-in signals ["quizQuestions" 0 "prompt"]))))
      (is (not (str/includes? form-body "Extra package file")))
      (is (= 404 (:status metadata-preview)))
      (is (= 303 (:status save)))
      (is (= 1 (count @lesson-rows)))
      (is (= {:disabled false
              :questions [{:id nil
                           :prompt "What is sound money?"
                           :answers [{:id nil :body "Gold" :correct? false}
                                     {:id nil :body "Silver" :correct? true}]}]}
             (:quiz (first @lesson-rows))))
      (is (= 1 (count @uploads)))
      (is (= "png-bytes" (get-in @uploads [0 :file :content])))))))

(deftest package-without-quiz-keeps-new-lesson-quiz-default
  (with-app {} (fn [app]
    (let [{:keys [ids]} app
          res (post-import app "sound-money" (readme))
          form (get-page app (get-in res [:headers "Location"]) {:user-id (:admin ids)})
          signals (form-signals (:body form))]
      (is (= 303 (:status res)))
      (is (= 200 (:status form)))
      (is (false? (get signals "quizEnabled")))
      (is (= [] (get signals "quizQuestions")))))))

(deftest invalid-quiz-blocks-import-in-modal
  (with-app {} (fn [app]
    (let [res (post-import app "sound-money"
                           (readme {:extra-frontmatter
                                    "quiz:\n  - question: Q?\n    answers: [A, B]\n    correct: 4\n"}))
          body (:body res)]
      (is (= 422 (:status res)))
      (is (str/includes? body "The package could not be imported"))
      (is (str/includes? body "out of range"))
      (is (empty? (stage-dirs (:store-root app))))
      (is (empty? @(:lesson-rows app)))
      (is (empty? @(:uploads app)))))))

(def ^:private curriculum-module-b-id #uuid "00000000-0000-0000-0000-0000000000b3")
(def ^:private curriculum-module-a-id #uuid "00000000-0000-0000-0000-0000000000a3")
(def ^:private curriculum-module-draft-id #uuid "00000000-0000-0000-0000-0000000000d3")

(defn- curriculum-modules-fixture
  []
  [{:id curriculum-module-b-id :slug "module-b" :title "Second Module"
    :summary "Summary" :topics [] :content "" :publish-at past
    :created-at (java.time.LocalDateTime/of 2026 12 1 0 0)}
   {:id curriculum-module-a-id :slug "module-a" :title "First Module"
    :summary "Summary" :topics [] :content "" :publish-at nil
    :created-at (java.time.LocalDateTime/of 2026 12 2 0 0)}
   {:id curriculum-module-draft-id :slug "draft-module" :title "Draft Module"
    :summary "Summary" :topics [] :content "" :publish-at nil
    :created-at (java.time.LocalDateTime/of 2026 12 3 0 0)}])

(defn- curriculum-readme
  [& {:keys [title summary topics thumbnail modules extra-frontmatter]
      :or {title "Liberty Protocol"
           summary "Classical liberalism and Bitcoin."
           topics ["libertarianism"]
           thumbnail "assets/deep/thumb.png"
           modules ["module-b" "module-a"]}}]
  (str "---\n"
       "title: " title "\n"
       "summary: " summary "\n"
       "topics: [" (str/join ", " topics) "]\n"
       "thumbnail: " thumbnail "\n"
       (if (seq modules)
         (str "modules:\n" (str/join "" (map #(str "  - " % "\n") modules)))
         "modules: []\n")
       (or extra-frontmatter "")
       "---\n"
       "## Introduction\n\nBody.\n"))

(defn- curriculum-save-params
  [token staged-url overrides]
  (merge {:title "Liberty Protocol"
          :slug "liberty-protocol"
          :summary "Classical liberalism and Bitcoin."
          :topics "libertarianism"
          :content "## Introduction\n\nBody."
          :thumbnail-url staged-url
          :import-token token
          :module-ids [(str curriculum-module-a-id) (str curriculum-module-b-id)]
          :module-order (str curriculum-module-b-id "," curriculum-module-a-id)}
         overrides))

(deftest import-modal-offers-curriculum
  (with-app {} (fn [app]
    (let [body (:body (get-page app "/learn/admin" {:user-id (:admin (:ids app))}))]
      (is (str/includes? body "value=\"curriculum\""))
      (is (str/includes? body "Curriculum"))))))

(deftest passing-curriculum-import-prefills-form-in-frontmatter-order
  (with-app {:module-rows (atom (curriculum-modules-fixture))}
    (fn [app]
      (let [{:keys [ids]} app
            res (post-import app "liberty-protocol"
                             (curriculum-readme {:extra-frontmatter "reward: 50\n"})
                             {:kind "curriculum" :extra-files {"notes/source.txt" "note"}})
            location (get-in res [:headers "Location"])
            token (location-token res)
            form (get-page app location {:user-id (:admin ids)})
            form-body (:body form)
            preview-path (str "/learn/admin/import/staged/" token "/thumbnail")
            preview (get-page app preview-path {:user-id (:admin ids)})
            position-of #(str/index-of form-body (str %))]
        (is (= 303 (:status res)))
        (is (str/starts-with? location "/learn/admin/curriculum/new?import="))
        (is (string? token))
        (is (empty? @(:curriculum-rows app)))
        (is (empty? @(:uploads app)))
        (is (= 200 (:status form)))
        (is (str/includes? form-body "Liberty Protocol"))
        (is (re-find #"name=\"slug\"[^>]*value=\"liberty-protocol\"" form-body))
        (is (str/includes? form-body "Classical liberalism and Bitcoin."))
        (is (str/includes? form-body "## Introduction"))
        (is (str/includes? form-body "libertarianism"))
        (is (str/includes? form-body "Import warnings"))
        (is (str/includes? form-body "notes/source.txt"))
        (is (str/includes? form-body "reward"))
        (is (str/includes? form-body "not in the shared catalogue"))
        (is (str/includes? form-body (str/replace preview-path "/" "\\/")))
        (is (str/includes? form-body "name=\"import-token\""))
        (is (str/includes? form-body "Discard import"))
        (is (re-find (re-pattern (str "name=\"module-order\"[^>]*value=\""
                                      curriculum-module-b-id "," curriculum-module-a-id "\""))
                     form-body))
        (is (re-find (re-pattern (str "<input[^>]*checked=\"checked\"[^>]*name=\"module-ids\"[^>]*value=\""
                                      curriculum-module-b-id "\""))
                     form-body))
        (is (re-find (re-pattern (str "<input[^>]*checked=\"checked\"[^>]*name=\"module-ids\"[^>]*value=\""
                                      curriculum-module-a-id "\""))
                     form-body))
        (is (< (position-of curriculum-module-b-id) (position-of curriculum-module-a-id)))
        (is (= 200 (:status preview)))
        (is (= "png-bytes" (String. ^bytes (:body preview) "UTF-8")))
        (is (= "image/png" (get-in preview [:headers "Content-Type"])))))))

(deftest curriculum-import-type-mismatch-stays-in-modal
  (with-app {}
    (fn [app]
      (let [lesson-like (post-import app "liberty-protocol"
                                     (curriculum-readme {:modules []
                                                         :extra-frontmatter "video: assets/v.mp4\nquiz: []\n"})
                                     {:kind "curriculum"})
            module-like (post-import app "liberty-protocol"
                                     (curriculum-readme {:modules []
                                                         :extra-frontmatter "lessons: []\n"})
                                     {:kind "curriculum"})]
        (is (= 422 (:status lesson-like)))
        (is (str/includes? (:body lesson-like) "looks like a Lesson"))
        (is (str/includes? (:body lesson-like) "id=\"import-modal\""))
        (is (= 422 (:status module-like)))
        (is (str/includes? (:body module-like) "looks like a Module"))
        (is (empty? (stage-dirs (:store-root app))))
        (is (empty? @(:curriculum-rows app)))))))

(deftest curriculum-import-reference-failures-stay-in-modal
  (with-app {:module-rows (atom (curriculum-modules-fixture))}
    (fn [app]
      (let [res (post-import app "liberty-protocol"
                             (curriculum-readme {:modules ["module-b" "missing-module" "module-b" 42]})
                             {:kind "curriculum"})
            body (:body res)]
        (is (= 422 (:status res)))
        (is (str/includes? body "id=\"import-modal\""))
        (is (str/includes? body "missing-module"))
        (is (str/includes? body "Import the Module first"))
        (is (str/includes? body "duplicate"))
        (is (str/includes? body "item 4"))
        (is (str/includes? body "Module Slug"))
        (is (empty? (stage-dirs (:store-root app))))
        (is (empty? @(:curriculum-rows app)))))))

(deftest curriculum-import-accepts-draft-module-references
  (with-app {:module-rows (atom (curriculum-modules-fixture))}
    (fn [app]
      (let [{:keys [ids]} app
            res (post-import app "draft-path"
                             (curriculum-readme {:modules ["draft-module"]})
                             {:kind "curriculum"})
            token (location-token res)
            form (get-page app (get-in res [:headers "Location"]) {:user-id (:admin ids)})]
        (is (= 303 (:status res)))
        (is (= 200 (:status form)))
        (is (str/includes? (:body form) "Draft"))
        (is (str/includes? (:body form) (str curriculum-module-draft-id)))))))

(deftest saving-imported-curriculum-uploads-thumbnail-and-creates-ordered-links
  (with-app {:module-rows (atom (curriculum-modules-fixture))}
    (fn [app]
      (let [{:keys [ids curriculum-rows uploads]} app
            res (post-import app "liberty-protocol" (curriculum-readme) {:kind "curriculum"})
            token (location-token res)
            staged-url (str "/learn/admin/import/staged/" token "/thumbnail")
            save (session-cookie app :post "/learn/admin/curriculum"
                                 {:session {:user-id (:admin ids)}
                                  :params (curriculum-save-params token staged-url {})})
            saved (first @curriculum-rows)]
        (is (= 303 (:status save)))
        (is (str/starts-with? (get-in save [:headers "Location"]) "/learn/admin/curriculum/"))
        (is (str/ends-with? (get-in save [:headers "Location"]) "/edit?saved=1"))
        (is (= 1 (count @curriculum-rows)))
        (is (= "Liberty Protocol" (:title saved)))
        (is (= "liberty-protocol" (:slug saved)))
        (is (= ["libertarianism"] (:topics saved)))
        (is (= "## Introduction\n\nBody." (:content saved)))
        (is (= [curriculum-module-b-id curriculum-module-a-id] (:module-ids saved)))
        (is (= "public/abc.png" (:thumbnail-key saved)))
        (is (nil? (:publish-at saved)))
        (is (= 1 (count @uploads)))
        (is (= "png-bytes" (get-in @uploads [0 :file :content])))
        (is (= :public (get-in @uploads [0 :visibility])))
        (is (= (:admin ids) (get-in @uploads [0 :owner-user-id])))
        (is (= "thumbnail" (get-in @uploads [0 :module])))
        (is (= 404 (:status (get-page app (str "/learn/admin/curriculum/new?import=" token)
                                      {:user-id (:admin ids)}))))
        (is (= 404 (:status (get-page app staged-url {:user-id (:admin ids)}))))
        (is (empty? (stage-dirs (:store-root app))))
        (let [second-save (session-cookie app :post "/learn/admin/curriculum"
                                          {:session {:user-id (:admin ids)}
                                           :params (curriculum-save-params token staged-url {})})]
          (is (= 404 (:status second-save)))
          (is (= 1 (count @curriculum-rows))))))))

(deftest curriculum-import-save-validation-failure-keeps-stage-and-retries
  (with-app {:module-rows (atom (curriculum-modules-fixture))}
    (fn [app]
      (let [{:keys [ids uploads curriculum-rows]} app
            res (post-import app "liberty-protocol" (curriculum-readme) {:kind "curriculum"})
            token (location-token res)
            location (get-in res [:headers "Location"])
            staged-url (str "/learn/admin/import/staged/" token "/thumbnail")
            bad (session-cookie app :post "/learn/admin/curriculum"
                                {:session {:user-id (:admin ids)}
                                 :params (curriculum-save-params token staged-url {:title ""})})]
        (is (= 422 (:status bad)))
        (is (str/includes? (:body bad) "Title must be 1 to 120 characters."))
        (is (str/includes? (:body bad) "Import warnings"))
        (is (str/includes? (:body bad) "name=\"import-token\""))
        (is (empty? @uploads))
        (is (empty? @curriculum-rows))
        (is (= 200 (:status (get-page app location {:user-id (:admin ids)}))))
        (is (= 200 (:status (get-page app staged-url {:user-id (:admin ids)}))))
        (let [good (session-cookie app :post "/learn/admin/curriculum"
                                   {:session {:user-id (:admin ids)}
                                    :params (curriculum-save-params token staged-url {})})]
          (is (= 303 (:status good)))
          (is (= 1 (count @curriculum-rows)))
          (is (= [curriculum-module-b-id curriculum-module-a-id]
                 (:module-ids (first @curriculum-rows)))))))))

(deftest discard-and-expiry-purge-curriculum-stage
  (with-app {:module-rows (atom (curriculum-modules-fixture))}
    (fn [app]
      (let [{:keys [ids clock]} app
            first-res (post-import app "liberty-protocol" (curriculum-readme) {:kind "curriculum"})
            first-token (location-token first-res)
            first-location (get-in first-res [:headers "Location"])
            discard (session-cookie app :post (str "/learn/admin/import/" first-token "/discard")
                                    {:session {:user-id (:admin ids)}})]
        (is (= 303 (:status discard)))
        (is (= "/learn/admin" (get-in discard [:headers "Location"])))
        (is (= 404 (:status (get-page app first-location {:user-id (:admin ids)}))))
        (is (empty? (stage-dirs (:store-root app))))
        (let [second-res (post-import app "liberty-protocol" (curriculum-readme) {:kind "curriculum"})
              second-location (get-in second-res [:headers "Location"])]
          (is (= 303 (:status second-res)))
          (reset! clock (Instant/parse "2026-12-15T11:00:01Z"))
          (is (= 404 (:status (get-page app second-location {:user-id (:admin ids)}))))
          (is (empty? (stage-dirs (:store-root app)))))))))

(deftest existing-curriculum-slug-is-a-warning-and-save-still-validates-uniqueness
  (let [curricula (atom [{:id (random-uuid)
                          :title "Existing Curriculum"
                          :slug "liberty-protocol"
                          :summary "Old"
                          :topics []
                          :content ""
                          :publish-at nil
                          :created-at past}])]
    (with-app {:module-rows (atom (curriculum-modules-fixture))
               :curriculum-rows curricula}
      (fn [app]
        (let [{:keys [ids]} app
              res (post-import app "liberty-protocol" (curriculum-readme) {:kind "curriculum"})
              token (location-token res)
              location (get-in res [:headers "Location"])
              form (get-page app location {:user-id (:admin ids)})
              staged-url (str "/learn/admin/import/staged/" token "/thumbnail")
              unchanged (session-cookie app :post "/learn/admin/curriculum"
                                        {:session {:user-id (:admin ids)}
                                         :params (curriculum-save-params token staged-url {})})
              renamed (session-cookie app :post "/learn/admin/curriculum"
                                      {:session {:user-id (:admin ids)}
                                       :params (curriculum-save-params token staged-url
                                                                       {:slug "liberty-protocol-v2"})})]
          (is (= 303 (:status res)))
          (is (= 200 (:status form)))
          (is (str/includes? (:body form) "Existing Curriculum"))
          (is (str/includes? (:body form) "already used"))
          (is (= 422 (:status unchanged)))
          (is (str/includes? (:body unchanged) "already used by Existing Curriculum"))
          (is (= 303 (:status renamed)))
          (is (= "liberty-protocol-v2" (:slug (last @curricula)))))))))

(deftest curriculum-failed-save-after-upload-removes-new-asset-and-keeps-stage
  (let [calls (atom 0)
        opts {:module-rows (atom (curriculum-modules-fixture))
              :curriculum-repo-opts
              {:find-curriculum-by-slug (fn [_]
                                          (when (= 2 (swap! calls inc))
                                            {:id (random-uuid) :title "Race"}))}
              :upload-result [:ok {:key "public/new.png"
                                   :deduplicated? false
                                   :asset {:id #uuid "00000000-0000-0000-0000-000000000099"}}
                              nil]}]
    (with-app opts
      (fn [app]
        (let [{:keys [ids deleted-objects deleted-assets]} app
              res (post-import app "liberty-protocol" (curriculum-readme) {:kind "curriculum"})
              token (location-token res)
              staged-url (str "/learn/admin/import/staged/" token "/thumbnail")
              save (session-cookie app :post "/learn/admin/curriculum"
                                   {:session {:user-id (:admin ids)}
                                    :params (curriculum-save-params token staged-url {})})]
          (is (= 422 (:status save)))
          (is (= ["public/new.png"] @deleted-objects))
          (is (= [#uuid "00000000-0000-0000-0000-000000000099"] @deleted-assets))
          (is (= 200 (:status (get-page app (str "/learn/admin/curriculum/new?import=" token)
                                        {:user-id (:admin ids)}))))
          (is (= 200 (:status (get-page app staged-url {:user-id (:admin ids)}))))
          (is (empty? @(:curriculum-rows app))))))))

(defn- fake-github
  [{:keys [refs files fetch-errors ref-errors]
    :or {refs {"main" "sha-main"}
         files {"sha-main" {"sound-money/README.md" (readme)
                            "sound-money/assets/deep/thumb.png"
                            {:bytes (.getBytes "png-bytes" "UTF-8")
                             :content-type "image/png"}}}}}]
  (let [fetched (atom [])
        resolved (atom [])]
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
     :fetched fetched
     :resolved resolved}))

(defn- post-github-import
  [{:keys [ids] :as app} github-url]
  (session-cookie app :post "/learn/admin/import"
                  {:session {:user-id (:admin ids)}
                   :params {:kind "lesson" :github-url github-url}}))

(deftest studio-modal-offers-public-github-folder-url
  (with-app {} (fn [app]
    (let [res (get-page app "/learn/admin" {:user-id (:admin (:ids app))})
          body (:body res)]
      (is (= 200 (:status res)))
      (is (str/includes? body "name=\"github-url\""))
      (is (str/includes? body "GitHub folder URL"))
      (is (not (str/includes? body "github-token")))
      (is (not (str/includes? body "GitHub token")))))))

(deftest github-import-stages-and-saves-same-as-folder-import
  (let [{:keys [client fetched]}
        (fake-github
         {:refs {"feature/import" "sha-import"}
          :files {"sha-import" {"packages/sound-money/README.md"
                                (readme {:extra-frontmatter "reward: 50\n"})
                                "packages/sound-money/assets/deep/thumb.png"
                                {:bytes (.getBytes "png-bytes" "UTF-8")
                                 :content-type "image/png"}
                                "packages/sound-money/notes/unrelated.txt" "do not fetch"}}})]
    (with-app {:github-client client} (fn [app]
      (let [{:keys [ids lesson-rows uploads]} app
            res (post-github-import app "https://github.com/acme/learn/tree/feature/import/packages/sound-money/")
            location (get-in res [:headers "Location"])
            token (location-token res)
            form (get-page app location {:user-id (:admin ids)})
            form-body (:body form)
            staged-url (str "/learn/admin/import/staged/" token "/thumbnail")
            preview (get-page app staged-url {:user-id (:admin ids)})]
        (is (= 303 (:status res)))
        (is (str/starts-with? location "/learn/admin/lesson/new?import="))
        (is (= ["packages/sound-money/README.md"
                "packages/sound-money/assets/deep/thumb.png"]
               @fetched))
        (is (empty? @lesson-rows))
        (is (empty? @uploads))
        (is (= 200 (:status form)))
        (is (str/includes? form-body "Sound Money"))
        (is (str/includes? form-body "Why scarcity matters."))
        (is (str/includes? form-body "Import warnings"))
        (is (str/includes? form-body "reward"))
        (is (str/includes? form-body "Discard import"))
        (is (= 200 (:status preview)))
        (is (= "png-bytes" (String. ^bytes (:body preview) "UTF-8")))
        (let [save (session-cookie app :post "/learn/admin/lesson"
                                   {:session {:user-id (:admin ids)}
                                    :params {:title "Sound Money" :slug "sound-money"
                                             :summary "Why scarcity matters."
                                             :topics "bitcoin, new topic"
                                             :content "## Introduction\n\nBody."
                                             :thumbnail-url staged-url :import-token token
                                             :reward-obj "0" :publish-timing "draft"}})]
          (is (= 303 (:status save))))
        (is (= 1 (count @lesson-rows)))
        (is (= "public/abc.png" (:thumbnail-key (first @lesson-rows))))
        (is (= 1 (count @uploads))))))))
(deftest github-import-rejects-invalid-url-shapes-in-modal
  (doseq [[label url]
          [["repository root" "https://github.com/acme/learn"]
           ["tree root" "https://github.com/acme/learn/tree/main"]
           ["blob" "https://github.com/acme/learn/blob/main/sound-money/README.md"]
           ["non-https" "http://github.com/acme/learn/tree/main/sound-money"]
           ["other host" "https://gitlab.com/acme/learn/tree/main/sound-money"]]]
    (testing label
      (let [{:keys [client fetched]} (fake-github {})]
        (with-app {:github-client client} (fn [app]
          (let [res (post-github-import app url)
                body (:body res)]
            (is (= 422 (:status res)))
            (is (str/includes? body "The package could not be imported"))
            (is (str/includes? body "id=\"import-modal\""))
            (is (str/includes? body "https://github.com/"))
            (is (empty? @fetched))
            (is (empty? (stage-dirs (:store-root app)))))))))))

(deftest github-import-access-path-rate-and-network-failures-show-in-modal
  (doseq [[label opts url expected]
          [["inaccessible repository" {:refs {}}
            "https://github.com/acme/learn/tree/main/sound-money" "public"]
           ["missing folder" {:fetch-errors {"sound-money/README.md" {:error :not-found}}}
            "https://github.com/acme/learn/tree/main/sound-money" "README.md"]
           ["missing referenced file" {:files {"sha-main" {"sound-money/README.md" (readme)}}}
            "https://github.com/acme/learn/tree/main/sound-money" "Thumbnail"]
           ["rate limit" {:ref-errors {"main" {:error :rate-limited}}}
            "https://github.com/acme/learn/tree/main/sound-money" "rate limit"]
           ["network failure" {:ref-errors {"main" {:error :network}}}
            "https://github.com/acme/learn/tree/main/sound-money" "Could not reach GitHub"]]]
    (testing label
      (let [{:keys [client]} (fake-github opts)]
        (with-app {:github-client client} (fn [app]
          (let [res (post-github-import app url)
                body (:body res)]
            (is (= 422 (:status res)))
            (is (str/includes? body "The package could not be imported"))
            (is (str/includes? body expected) body)
            (is (str/includes? body "id=\"import-modal\""))
            (is (empty? (stage-dirs (:store-root app)))))))))))

(deftest github-import-stops-oversized-fetches
  (testing "thumbnail over the image limit"
    (let [{:keys [client fetched]}
          (fake-github
           {:files {"sha-main" {"sound-money/README.md" (readme)
                                "sound-money/assets/deep/thumb.png"
                                {:bytes (.getBytes "x" "UTF-8")
                                 :size (inc (* 25 1024 1024))}}}})]
      (with-app {:github-client client} (fn [app]
        (let [res (post-github-import app "https://github.com/acme/learn/tree/main/sound-money")
              body (:body res)]
          (is (= 422 (:status res)))
          (is (str/includes? body "25 MB"))
          (is (= ["sound-money/README.md" "sound-money/assets/deep/thumb.png"] @fetched))
          (is (empty? (stage-dirs (:store-root app)))))))))
  (testing "package over the 150 MB limit"
    (let [{:keys [client fetched]}
          (fake-github
           {:files {"sha-main" {"sound-money/README.md"
                                {:bytes (.getBytes "x" "UTF-8")
                                 :size (inc (* 150 1024 1024))}}}})]
      (with-app {:github-client client} (fn [app]
        (let [res (post-github-import app "https://github.com/acme/learn/tree/main/sound-money")
              body (:body res)]
          (is (= 422 (:status res)))
          (is (str/includes? body "150 MB"))
          (is (= ["sound-money/README.md"] @fetched))
          (is (empty? (stage-dirs (:store-root app)))))))))
)

(defn- bundled-dir
  [kind]
  (case kind
    :lesson "resources/learn-examples/lessons/non-aggression-principle"
    :module "resources/learn-examples/modules/liberalism-101"
    :curriculum "resources/learn-examples/curricula/liberty-protocol"))

(defn- bundled-folder
  [kind]
  (.getName ^File (io/file (bundled-dir kind))))

(defn- bundled-files
  [kind]
  (let [root (io/file (bundled-dir kind))
        base (.toPath root)]
    (into (sorted-map)
          (for [^File f (file-seq root)
                :when (.isFile f)]
            [(str/replace (str (.relativize base (.toPath f))) File/separator "/")
             (Files/readAllBytes (.toPath f))]))))

(defn- bundled-body
  [kind]
  (nth (str/split (String. ^bytes (get (bundled-files kind) "README.md") "UTF-8")
                  #"(?m)^---\r?\n"
                  3)
       2))

(defn- bundled-upload-result
  [upload]
  [:ok {:key (str "public/" (get-in upload [:file :filename]))
        :deduplicated? false
        :asset {:id (random-uuid)}}
   nil])

(defn- post-bundled-import
  ([app kind source]
   (post-bundled-import app kind source kind))
  ([{:keys [ids] :as app} kind source selected-kind]
   (let [folder (bundled-folder kind)
         files (bundled-files kind)
         session {:user-id (:admin ids)}
         selected (name selected-kind)
         common {:session session
                 :params {:kind selected}}]
     (case source
       :folder
       (session-cookie app :post "/learn/admin/import"
                       (assoc common
                              :multipart {"kind" selected
                                          "package-name" folder
                                          "package-files"
                                          (mapv (fn [[path bs]]
                                                  {:filename (str folder "/" path)
                                                   :content-type (if (str/ends-with? path ".md")
                                                                   "text/markdown"
                                                                   "application/octet-stream")
                                                   :bytes bs})
                                                files)}))
       :zip
       (session-cookie app :post "/learn/admin/import"
                       (assoc common
                              :multipart {"kind" selected
                                          "source" "zip"
                                          "package-zip"
                                          {:filename "package.zip"
                                           :content-type "application/zip"
                                           :bytes (zip-bytes
                                                   (map (fn [[path bs]]
                                                          [(str folder "/" path) bs])
                                                        files))}}))
       :github
       (session-cookie app :post "/learn/admin/import"
                       {:session session
                        :params {:kind selected
                                 :github-url (str "https://github.com/acme/learn/tree/main/examples/"
                                                  folder)}})))))

(defn- bundled-github-files
  []
  (let [files (into {}
                    (for [kind [:lesson :module :curriculum]
                          [path bs] (bundled-files kind)]
                      [(str "examples/" (bundled-folder kind) "/" path)
                       {:bytes bs
                        :content-type (if (str/ends-with? path ".md")
                                        "text/markdown"
                                        "application/octet-stream")}]))]
    (assoc files "examples/liberalism-101/notes/helper.txt" "not referenced")))

(defn- bundled-form
  [{:keys [ids] :as app} res]
  (let [location (get-in res [:headers "Location"])
        token (location-token res)
        form (get-page app location {:user-id (:admin ids)})
        body (:body form)]
    {:location location
     :token token
     :status (:status form)
     :body body
     :signals (form-signals body)}))

(defn- lesson-save-params
  [{:keys [token body signals]}]
  {:title (get signals "title")
   :slug (get signals "slug")
   :summary (get signals "summary")
   :topics (str/join ", " (get signals "topics"))
   :content (get signals "content")
   :quiz-json (hidden-value body "quiz-json")
   :thumbnail-url (get signals "thumbnailUrl")
   :video-source (get signals "videoUrl")
   :import-token token
   :reward-obj "0"
   :publish-timing "draft"})

(defn- content-save-params
  [kind {:keys [token body signals]}]
  (let [child-param (if (= kind :module) :lesson-ids :module-ids)
        order-param (if (= kind :module) :lesson-order :module-order)
        order (hidden-value body (name order-param))]
    {:title (get signals "title")
     :slug (get signals "slug")
     :summary (get signals "summary")
     :topics (str/join ", " (get signals "topics"))
     :content (get signals "content")
     :thumbnail-url (get signals "thumbnailUrl")
     :import-token token
     child-param (if (str/blank? order) [] (str/split order #","))
     order-param order}))

(defn- save-bundled-form!
  [{:keys [ids] :as app} kind form]
  (let [path (case kind
               :lesson "/learn/admin/lesson"
               :module "/learn/admin/module"
               :curriculum "/learn/admin/curriculum")
        params (if (= kind :lesson)
                 (lesson-save-params form)
                 (content-save-params kind form))]
    (session-cookie app :post path
                    {:session {:user-id (:admin ids)} :params params})))

(deftest bundled-examples-import-and-save-in-dependency-order-through-every-source
  (doseq [source [:folder :zip :github]]
    (testing (str "source: " (name source))
      (let [{:keys [client fetched]}
            (when (= source :github)
              (fake-github {:files {"sha-main" (bundled-github-files)}}))]
        (with-app (cond-> {:upload-result bundled-upload-result}
                    client (assoc :github-client client))
          (fn [app]
            (let [{:keys [ids lesson-rows module-rows curriculum-rows uploads]} app
                  admin {:user-id (:admin ids)}
                  lesson-res (post-bundled-import app :lesson source)
                  lesson-form (bundled-form app lesson-res)]
              (is (= 303 (:status lesson-res)))
              (is (str/starts-with? (:location lesson-form) "/learn/admin/lesson/new?import="))
              (is (= 200 (:status lesson-form)))
              (is (str/includes? (:body lesson-form) "Non-Aggression Principle"))
              (is (str/includes? (:body lesson-form) "Import warnings"))
              (is (str/includes? (:body lesson-form) "libertarianism"))
              (is (str/includes? (:body lesson-form) "Discard import"))
              (is (str/includes? (:body lesson-form) "assets/logical-foundations.jpg"))
              (is (= (alength ^bytes (get (bundled-files :lesson) "assets/thumbnail.jpg"))
                     (alength ^bytes (:body (get-page app (str "/learn/admin/import/staged/"
                                                               (:token lesson-form)
                                                               "/thumbnail")
                                                      admin)))))
              (is (= (alength ^bytes (get (bundled-files :lesson) "assets/video.mp4"))
                     (alength ^bytes (:body (get-page app (str "/learn/admin/import/staged/"
                                                               (:token lesson-form)
                                                               "/video")
                                                      admin)))))
              (is (empty? @lesson-rows))
              (is (empty? @uploads))
              (let [lesson-save (save-bundled-form! app :lesson lesson-form)
                    lesson (first @lesson-rows)]
                (is (= 303 (:status lesson-save)))
                (is (= 1 (count @lesson-rows)))
                (is (= "Non-Aggression Principle" (:title lesson)))
                (is (= "non-aggression-principle" (:slug lesson)))
                (is (= ["bitcoin" "libertarianism"] (:topics lesson)))
                (is (= (bundled-body :lesson) (:content lesson)))
                (is (str/includes? (:content lesson) "| Speech & expression |"))
                (is (str/starts-with? (:content lesson) "## Introduction"))
                (is (str/includes? (:content lesson)
                                   "![Logical derivation of the Non-Aggression Principle from self-ownership and property rights](assets/logical-foundations.jpg)"))
                (is (str/includes? (:content lesson)
                                   "![Peaceful voluntary interaction and respect for boundaries under the NAP](assets/nap-peaceful-handshake.jpg)"))
                (is (= "public/thumbnail.jpg" (:thumbnail-key lesson)))
                (is (= "public/video.mp4" (:video-key lesson)))
                (is (nil? (:video-url lesson)))
                (is (= {"assets/logical-foundations.jpg" "public/logical-foundations.jpg"
                        "assets/nap-peaceful-handshake.jpg" "public/nap-peaceful-handshake.jpg"}
                       (:markdown-images lesson)))
                (is (= 4 (count @uploads)))
                (is (= #{"thumbnail" "video" "image"} (set (map :module @uploads))))
                (is (= [1 1 1]
                       (mapv (fn [question]
                               (first (keep-indexed
                                       (fn [idx answer] (when (:correct? answer) idx))
                                       (:answers question))))
                             (get-in lesson [:quiz :questions]))))
                (is (= "Self-ownership of one's body and justly acquired property"
                       (get-in lesson [:quiz :questions 1 :answers 1 :body])))
                (is (false? (get-in lesson [:quiz :disabled])))
                (is (= 3 (count (get-in lesson [:quiz :questions]))))
                (let [preview (get-page app (str "/learn/admin/lesson/" (:id lesson) "/preview") admin)]
                  (is (= 200 (:status preview)))
                  (is (str/includes? (:body preview) "src=\"public/logical-foundations.jpg\""))
                  (is (str/includes? (:body preview) "src=\"public/nap-peaceful-handshake.jpg\""))
                  (is (str/includes? (:body preview) "src=\"public/video.mp4\""))
                  (is (not (str/includes? (:body preview) "src=\"assets/"))))
                (is (= 303 (:status (session-cookie
                                     app :post (str "/learn/admin/lesson/" (:id lesson) "/publish")
                                     {:session admin
                                      :params {:publish-timing "immediate"}}))))
                (let [page (get-page app "/learn/non-aggression-principle" admin)]
                  (is (= 200 (:status page)))
                  (is (str/includes? (:body page) "src=\"public/logical-foundations.jpg\""))
                  (is (str/includes? (:body page) "src=\"public/nap-peaceful-handshake.jpg\""))
                  (is (not (str/includes? (:body page) "src=\"assets/")))
                  (is (str/includes? (:body page) "What does the Non-Aggression Principle")))
                (is (empty? (stage-dirs (:store-root app))))

                (let [module-res (post-bundled-import app :module source)
                      module-form (bundled-form app module-res)]
                  (is (= 303 (:status module-res)))
                  (is (str/starts-with? (:location module-form) "/learn/admin/module/new?import="))
                  (is (= 200 (:status module-form)))
                  (is (str/includes? (:body module-form) "Liberalism 101"))
                  (is (str/includes? (:body module-form) "Import warnings"))
                  (is (str/includes? (:body module-form) "libertarianism"))
                  (is (str/includes? (:body module-form) (str (:id lesson))))
                  (is (= 404 (:status (get-page app (:location lesson-form) admin))))
                  (is (empty? @module-rows))
                  (is (= 4 (count @uploads)))
                  (let [module-save (save-bundled-form! app :module module-form)
                        module (first @module-rows)]
                    (is (= 303 (:status module-save)))
                    (is (= 1 (count @module-rows)))
                    (is (= "Liberalism 101" (:title module)))
                    (is (= "liberalism-101" (:slug module)))
                    (is (= ["libertarianism"] (:topics module)))
                    (is (= (bundled-body :module) (:content module)))
                    (is (= [(:id lesson)] (:lesson-ids module)))
                    (is (= "public/thumbnail.jpg" (:thumbnail-key module)))
                    (is (= 5 (count @uploads)))
                    (is (empty? (stage-dirs (:store-root app))))

                    (let [curriculum-res (post-bundled-import app :curriculum source)
                          curriculum-form (bundled-form app curriculum-res)]
                      (is (= 303 (:status curriculum-res)))
                      (is (str/starts-with? (:location curriculum-form)
                                            "/learn/admin/curriculum/new?import="))
                      (is (= 200 (:status curriculum-form)))
                      (is (str/includes? (:body curriculum-form)
                                         "Liberty Protocol: Classical Liberalism &amp; Bitcoin"))
                      (is (str/includes? (:body curriculum-form) "Import warnings"))
                      (is (str/includes? (:body curriculum-form) "libertarianism"))
                      (is (str/includes? (:body curriculum-form) (str (:id module))))
                      (is (empty? @curriculum-rows))
                      (let [curriculum-save (save-bundled-form! app :curriculum curriculum-form)
                            curriculum (first @curriculum-rows)]
                        (is (= 303 (:status curriculum-save)))
                        (is (= 1 (count @curriculum-rows)))
                        (is (= "Liberty Protocol: Classical Liberalism & Bitcoin" (:title curriculum)))
                        (is (= "liberty-protocol" (:slug curriculum)))
                        (is (= ["bitcoin" "libertarianism"] (:topics curriculum)))
                        (is (= (bundled-body :curriculum) (:content curriculum)))
                        (is (= [(:id module)] (:module-ids curriculum)))
                        (is (= "public/thumbnail.jpg" (:thumbnail-key curriculum)))
                        (is (= 6 (count @uploads)))
                        (is (empty? (stage-dirs (:store-root app))))
                        (when fetched
                          (is (not-any? #(str/includes? % "notes/helper.txt") @fetched))))))))))))))
)


(defn- assert-discard-form-is-outside-main-form
  [body main-form-id]
  (let [discard-index (str/index-of body "id=\"discard-import-form\"")
        main-index (str/index-of body (str "id=\"" main-form-id "\""))
        close-index (when main-index (str/index-of body "</form>" main-index))]
    (is (some? discard-index))
    (is (some? main-index))
    (is (some? close-index))
    (is (< discard-index main-index))
    (let [main-form (subs body main-index close-index)]
      (is (not (str/includes? main-form "<form")))
      (is (str/includes? main-form "Save"))
      (is (str/includes? main-form "form=\"discard-import-form\"")))))

(deftest prefilled-import-forms-keep-discard-outside-the-main-form
  (with-app {:lesson-rows (atom (module-lessons-fixture))
             :module-rows (atom (curriculum-modules-fixture))}
    (fn [app]
      (let [{:keys [ids]} app
            admin {:user-id (:admin ids)}
            lesson-res (post-import app "sound-money" (readme))
            module-res (post-import app "liberalism-101" (module-readme) {:kind "module"})
            curriculum-res (post-import app "liberty-protocol" (curriculum-readme) {:kind "curriculum"})]
        (is (= 303 (:status lesson-res)))
        (is (= 303 (:status module-res)))
        (is (= 303 (:status curriculum-res)))
        (assert-discard-form-is-outside-main-form
         (:body (get-page app (get-in lesson-res [:headers "Location"]) admin))
         "lesson-form")
        (assert-discard-form-is-outside-main-form
         (:body (get-page app (get-in module-res [:headers "Location"]) admin))
         "content-form")
        (assert-discard-form-is-outside-main-form
         (:body (get-page app (get-in curriculum-res [:headers "Location"]) admin))
         "content-form")))))

(deftest import-tokens-cannot-cross-content-kinds
  (with-app {:lesson-rows (atom (module-lessons-fixture))
             :module-rows (atom (curriculum-modules-fixture))}
    (fn [app]
      (let [{:keys [ids lesson-rows module-rows]} app
            admin {:user-id (:admin ids)}
            module-res (post-import app "liberalism-101" (module-readme) {:kind "module"})
            module-token (location-token module-res)
            lesson-res (post-import app "sound-money" (readme))
            lesson-token (location-token lesson-res)
            module-count (count @module-rows)]
        (is (= 303 (:status module-res)))
        (is (= 303 (:status lesson-res)))
        (is (= 200 (:status (get-page app (get-in module-res [:headers "Location"]) admin))))
        (is (= 200 (:status (get-page app (get-in lesson-res [:headers "Location"]) admin))))
        (is (= 404 (:status (get-page app (str "/learn/admin/lesson/new?import=" module-token)
                                       admin))))
        (is (= 404 (:status (get-page app (str "/learn/admin/curriculum/new?import=" module-token)
                                       admin))))
        (is (= 404 (:status (session-cookie
                             app :post "/learn/admin/lesson"
                             {:session admin
                              :params {:title "Liberalism 101"
                                       :slug "liberalism-101"
                                       :summary "Core principles of liberalism."
                                       :topics "libertarianism"
                                       :content ""
                                       :thumbnail-url (str "/learn/admin/import/staged/"
                                                           module-token "/thumbnail")
                                       :import-token module-token
                                       :reward-obj "0"
                                       :publish-timing "draft"}}))))
        (is (= 2 (count @lesson-rows)))
        (is (= 404 (:status (get-page app (str "/learn/admin/module/new?import=" lesson-token)
                                       admin))))
        (is (= 404 (:status (get-page app (str "/learn/admin/curriculum/new?import=" lesson-token)
                                       admin))))
        (is (= 404 (:status (session-cookie
                             app :post "/learn/admin/module"
                             {:session admin
                              :params {:title "Sound Money"
                                       :slug "sound-money"
                                       :summary "Why scarcity matters."
                                       :topics "bitcoin"
                                       :content ""
                                       :thumbnail-url (str "/learn/admin/import/staged/"
                                                           lesson-token "/thumbnail")
                                       :import-token lesson-token}}))))
        (is (= module-count (count @module-rows)))))))

(deftest bundled-examples-type-mismatch-blocks-across-kinds-and-sources
  (doseq [source [:folder :zip :github]]
    (testing (str "source: " (name source))
      (let [{:keys [client]}
            (when (= source :github)
              (fake-github {:files {"sha-main" (bundled-github-files)}}))]
        (with-app (cond-> {}
                    client (assoc :github-client client))
          (fn [app]
            (doseq [[package-kind selected-kind expected]
                    [[:lesson :module "Lesson"]
                     [:lesson :curriculum "Lesson"]
                     [:module :lesson "Module"]
                     [:module :curriculum "Module"]
                     [:curriculum :lesson "Curriculum"]
                     [:curriculum :module "Curriculum"]]]
              (testing (str (name package-kind) " as " (name selected-kind))
                (let [res (post-bundled-import app package-kind source selected-kind)
                      body (:body res)]
                  (is (= 422 (:status res)))
                  (is (str/includes? body "The package could not be imported"))
                  (is (str/includes? body (str "looks like a " expected)))
                  (is (str/includes? body "id=\"import-modal\""))
                  (is (empty? (stage-dirs (:store-root app))))
                  (is (empty? @(:lesson-rows app)))
                  (is (empty? @(:module-rows app)))
                  (is (empty? @(:curriculum-rows app)))
                  (is (empty? @(:uploads app))))))))))))

(deftest package-and-per-file-limits-block-across-sources
  (testing "file count over 200"
    (let [extra (into {} (map (fn [i] [(str "extra-" i ".txt") "x"])) (range 200))
          readme-content (readme {:body (str "## Body\n\n"
                                             (str/join "\n"
                                                       (map (fn [i]
                                                              (str "![Image " i "](assets/image-" i ".png)"))
                                                            (range 200))))})
          {:keys [client]} (fake-github
                            {:files {"sha-main" {"sound-money/README.md" readme-content}}})]
      (with-app {} (fn [app]
        (let [res (post-import app "sound-money" (readme) {:extra-files extra})]
          (is (= 422 (:status res)))
          (is (str/includes? (:body res) "200")))))
      (with-app {} (fn [app]
        (let [res (post-zip app (zip-entries "sound-money" (readme) {:extra-files extra}))]
          (is (= 422 (:status res)))
          (is (str/includes? (:body res) "200")))))
      (with-app {:github-client client} (fn [app]
        (let [res (post-github-import app "https://github.com/acme/learn/tree/main/sound-money")]
          (is (= 422 (:status res)))
          (is (str/includes? (:body res) "200")))))))
  (testing "per-file image limit"
    (let [config {:image-max-bytes (* 1024 1024)
                  :video-max-bytes (* 100 1024 1024)}
          oversized (apply str (repeat (inc (* 1024 1024)) "x"))
          {:keys [client]}
          (fake-github
           {:files {"sha-main" {"sound-money/README.md" (readme)
                                "sound-money/assets/deep/thumb.png"
                                {:bytes (.getBytes "x" "UTF-8")
                                 :size (inc (* 1024 1024))}}}})]
      (with-app {:upload-config config} (fn [app]
        (let [res (post-import app "sound-money" (readme) {:thumbnail-bytes oversized})]
          (is (= 422 (:status res)))
          (is (str/includes? (:body res) "too large"))
          (is (str/includes? (:body res) "assets/deep/thumb.png")))))
      (with-app {:upload-config config} (fn [app]
        (let [res (post-zip app (zip-entries "sound-money" (readme) {:thumbnail-bytes oversized}))]
          (is (= 422 (:status res)))
          (is (str/includes? (:body res) "too large"))
          (is (str/includes? (:body res) "assets/deep/thumb.png")))))
      (with-app {:upload-config config :github-client client} (fn [app]
        (let [res (post-github-import app "https://github.com/acme/learn/tree/main/sound-money")]
          (is (= 422 (:status res)))
          (is (str/includes? (:body res) "too large"))
          (is (str/includes? (:body res) "assets/deep/thumb.png")))))))
  (testing "package total size limit"
    (with-redefs [import-package/max-package-bytes 1024]
      (let [big (apply str (repeat 2000 "x"))
            {:keys [client]}
            (fake-github
             {:files {"sha-main" {"sound-money/README.md" (readme)
                                  "sound-money/assets/deep/thumb.png"
                                  {:bytes (.getBytes "x" "UTF-8")
                                   :size 2000}}}})]
        (with-app {} (fn [app]
          (let [res (post-import app "sound-money" (readme) {:thumbnail-bytes big})]
            (is (= 422 (:status res)))
            (is (str/includes? (:body res) "larger than")))))
        (with-app {} (fn [app]
          (let [res (post-zip app (zip-entries "sound-money" (readme) {:thumbnail-bytes big}))]
            (is (= 422 (:status res)))
            (is (str/includes? (:body res) "larger than")))))
        (with-app {:github-client client} (fn [app]
          (let [res (post-github-import app "https://github.com/acme/learn/tree/main/sound-money")]
            (is (= 422 (:status res)))
            (is (str/includes? (:body res) "larger than")))))))))

(deftest bundled-examples-stage-lifecycle-holds-across-kinds-and-sources
  (let [lessons (atom [{:id #uuid "00000000-0000-0000-0000-000000000101"
                        :slug "non-aggression-principle"
                        :title "Non-Aggression Principle"
                        :summary "Summary"
                        :topics []
                        :content ""
                        :reward-obj 0
                        :publish-at nil}])
        modules (atom [{:id #uuid "00000000-0000-0000-0000-000000000102"
                        :slug "liberalism-101"
                        :title "Liberalism 101"
                        :summary "Summary"
                        :topics []
                        :content ""
                        :publish-at nil}])]
    (doseq [source [:folder :zip :github]]
      (testing (str "source: " (name source))
        (let [{:keys [client]}
              (when (= source :github)
                (fake-github {:files {"sha-main" (bundled-github-files)}}))]
          (with-app (cond-> {:lesson-rows lessons :module-rows modules}
                      client (assoc :github-client client))
            (fn [app]
              (let [{:keys [ids clock]} app
                    admin {:user-id (:admin ids)}]
                (doseq [kind [:lesson :module :curriculum]]
                  (testing (str (name kind) " discard")
                    (reset! clock (Instant/parse "2026-12-15T10:00:00Z"))
                    (let [res (post-bundled-import app kind source)
                          token (location-token res)
                          location (get-in res [:headers "Location"])]
                      (is (= 303 (:status res)))
                      (is (= 200 (:status (get-page app location admin))))
                      (let [discard (session-cookie
                                     app :post (str "/learn/admin/import/" token "/discard")
                                     {:session admin})]
                        (is (= 303 (:status discard)))
                        (is (= "/learn/admin" (get-in discard [:headers "Location"]))))
                      (is (= 404 (:status (get-page app location admin))))
                      (is (empty? (stage-dirs (:store-root app))))))
                  (testing (str (name kind) " expiry")
                    (reset! clock (Instant/parse "2026-12-15T10:00:00Z"))
                    (let [res (post-bundled-import app kind source)
                          token (location-token res)
                          location (get-in res [:headers "Location"])]
                      (is (= 303 (:status res)))
                      (is (= 200 (:status (get-page app location admin))))
                      (reset! clock (Instant/parse "2026-12-15T11:00:01Z"))
                      (is (= 404 (:status (get-page app location admin))))
                      (is (= 404 (:status (get-page
                                           app
                                           (str "/learn/admin/import/staged/" token "/thumbnail")
                                           admin))))
                      (is (empty? (stage-dirs (:store-root app)))))))))))))))
