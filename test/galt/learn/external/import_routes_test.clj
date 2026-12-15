(ns galt.learn.external.import-routes-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [galt.core.domain.asset-repository :as asset-repo]
            [galt.core.infrastructure.web.helpers :as web-helpers]
            [galt.core.infrastructure.web.routes :as core-routes]
            [galt.learn.adapters.memory-staged-import-store :as memory-store]
            [galt.learn.domain.curriculum-repository :as curriculum-repo]
            [galt.learn.domain.lesson-repository :as repo]
            [galt.learn.domain.module-repository :as module-repo]
            [galt.learn.domain.staged-import-store :as staged-store]
            [galt.learn.domain.topic-repository :as topic-repo]
            [galt.learn.domain.topic-suggestion-repository :as topic-suggestion-repo]
            [galt.learn.external.routes :as learn-routes]
            [galt.users.domain.user-repository :as ur]
            [ring.middleware.session.memory :as memory]
            [ring.middleware.session.store :as ss]
            [ring.mock.request :as mock])
  (:import (java.io ByteArrayOutputStream)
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
  [& {:keys [title summary topics thumbnail extra-frontmatter]
      :or {title "Sound Money"
           summary "Why scarcity matters."
           topics ["bitcoin" "New Topic"]
           thumbnail "assets/deep/thumb.png"}}]
  (str "---\n"
       "title: " title "\n"
       "summary: " summary "\n"
       "topics: [" (str/join ", " topics) "]\n"
       "thumbnail: " thumbnail "\n"
       (or extra-frontmatter "")
       "---\n"
       "## Introduction\n\nBody with ![image](assets/deep/pic.png).\n"))

(defn- package-files
  [folder readme-content & [{:keys [thumbnail-bytes extra-files]
                             :or {thumbnail-bytes "png-bytes"}}]]
  (into [{:filename (str folder "/README.md") :content readme-content :content-type "text/markdown"}
         {:filename (str folder "/assets/deep/thumb.png") :content thumbnail-bytes :content-type "image/png"}]
        (map (fn [[path content]]
               {:filename (str folder "/" path) :content content :content-type "text/plain"}))
        (or extra-files {})))

(defn- empty-module-repo []
  (reify module-repo/ModuleRepository
    (list-modules [_ _] [])
    (count-modules [_] 0)
    (module-titles-by-lesson [_ _] {})))

(defn- empty-curriculum-repo []
  (reify curriculum-repo/CurriculumRepository
    (list-curricula [_ _] [])
    (count-curricula [_] 0)))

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
  ([{:keys [lesson-rows lesson-repo-opts upload-result] :as _opts}]
   (let [rows (or lesson-rows (atom []))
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
           (swap! uploads conj
                  (-> command
                      (assoc-in [:file :content] (slurp (:tempfile (:file command))))
                      (update :file dissoc :tempfile)))
           (or upload-result
               [:ok {:key "public/abc.png"
                     :deduplicated? false
                     :asset {:id (random-uuid)}}
                nil]))
         deps {:galt-url "http://localhost:8081"
               :asset-url identity
               :render web-helpers/render-html
               :with-new-layout web-helpers/with-new-layout
               :user-repo (reify ur/UserRepository
                            (find-user-by-id [_ id]
                              (cond
                                (#{admin-id other-admin-id} id) {:id id :admin true}
                                (= id user-id) {:id id})))
               :lesson-repo (fake-lesson-repo rows lesson-repo-opts)
               :module-repo (empty-module-repo)
               :curriculum-repo (empty-curriculum-repo)
               :topic-repo (fake-topic-repo #{"bitcoin"})
               :topic-suggestion-repo (empty-suggestion-repo)
               :upload-asset-use-case upload-asset-use-case
               :staged-import-store staged-store
               :file-storage {:delete-object (fn [key] (swap! deleted-objects conj key))}
               :asset-repo (reify asset-repo/AssetRepository
                             (delete-asset [_ id] (swap! deleted-assets conj id)))
               :upload-config {:image-max-bytes (* 25 1024 1024)
                               :video-max-bytes (* 100 1024 1024)}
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
  [{:keys [ids] :as app} folder readme-content & [{:keys [session extra-files thumbnail-bytes]
                                                   :or {session {:user-id (:admin ids)}
                                                        thumbnail-bytes "png-bytes"}}]]
  (session-cookie app :post "/learn/admin/import"
                  {:session session
                   :params {:kind "lesson" :package-name folder}
                   :multipart {"kind" "lesson"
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
        (.write zip (.getBytes (str content) "UTF-8"))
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
