(ns galt.learn.adapters.handlers
  (:require [clojure.string :as str]
            [galt.core.adapters.sse-helpers :refer [with-sse]]
            [galt.core.domain.asset-repository :as asset-repo]
            [galt.core.infrastructure.web.helpers :as web]
            [galt.learn.adapters.package-source :as package-source]
            [galt.learn.adapters.presentation.admin.content-form :as content-form]
            [galt.learn.adapters.presentation.admin.lesson-form :as lesson-form]
            [galt.learn.adapters.presentation.admin.preview :as preview]
            [galt.learn.adapters.presentation.admin.studio :as admin-studio]
            [galt.learn.adapters.presentation.learn :as learn]
            [galt.learn.adapters.presentation.lesson :as lesson]
            [galt.learn.adapters.presentation.quiz :as quiz-view]
            [galt.learn.domain.curriculum-repository :as cr]
            [galt.learn.domain.learning-progress-repository :as progress-repo]
            [galt.learn.domain.lesson-repository :as repo]
            [galt.learn.domain.module-repository :as mr]
            [galt.learn.domain.slug :as slug]
            [galt.learn.domain.staged-import-store :as staged-store]
            [galt.learn.domain.topic-repository :as topic-repo]
            [galt.learn.domain.topics :as topics]
            [galt.learn.domain.use-cases.catalog :as catalog]
            [galt.learn.domain.use-cases.content-form :as content-command]
            [galt.learn.domain.use-cases.dismiss-topic-suggestion :as dismiss-suggestion]
            [galt.learn.domain.use-cases.github-import :as github-import]
            [galt.learn.domain.use-cases.import-package :as package-import]
            [galt.learn.domain.use-cases.learning-progress :as lp]
            [galt.learn.domain.use-cases.lesson-form :as lesson-command]
            [galt.learn.domain.use-cases.list-topic-suggestions :as list-suggestions]
            [galt.learn.domain.use-cases.publish :as publish]
            [galt.learn.domain.use-cases.save-topic-suggestion :as save-topic-suggestion]
            [ring.util.http-status :as http-status])
  (:import (java.io File)
           (java.nio.file Files)))

(defn- form-lesson
  [{:keys [asset-url]} lesson]
  (assoc lesson
         :thumbnail-url (when (:thumbnail-key lesson) (asset-url (:thumbnail-key lesson)))
         :video-url (or (:video-url lesson)
                        (when (:video-key lesson) (asset-url (:video-key lesson))))))

(defn- published-content
  [{:keys [lesson-repo module-repo curriculum-repo asset-url]}]
  (let [now (java.time.LocalDateTime/now)
        decorate (fn [items] (map #(assoc % :thumbnail-url (some-> % :thumbnail-key asset-url)) items))]
    (catalog/published (decorate (repo/list-lessons lesson-repo {:published-before now}))
                       (decorate (mr/list-modules module-repo {:published-before now}))
                       (decorate (cr/list-curricula curriculum-repo {:published-before now})))))

(defn- decorate-catalog-lessons
  [{:keys [learning-progress-repo]} user-id lessons]
  (let [progress-by-id (lp/catalog-lesson-progress {:progress-repo learning-progress-repo}
                                                   user-id
                                                   lessons)]
    (map (fn [lesson]
           (let [{:keys [status has-quiz? read-minutes]} (get progress-by-id (:id lesson))]
             (assoc lesson
                    :read-minutes (or read-minutes (lp/read-minutes (:content lesson)))
                    :has-video? (boolean (or (:video-url lesson) (:video-key lesson)))
                    :has-quiz? (boolean has-quiz?)
                    :progress-status (or status :not-started)
                    :locked? (and (nil? user-id) (not (:is-free lesson))))))
         lessons)))

(defn show-learn
  [{:keys [render layout] :as deps} req]
  (let [user-id (get-in req [:session :user-id])
        content (update (published-content deps)
                        :lessons
                        #(decorate-catalog-lessons deps user-id %))]
    {:status http-status/ok
     :body (-> content
               (catalog/catalog {:view (get-in req [:query-params "view"])
                                 :topic (get-in req [:query-params "topic"])})
               (assoc :logged-in? (some? user-id))
               learn/present
               layout
               render)}))

(defn- published-lessons
  [{:keys [lesson-repo]}]
  (repo/list-lessons lesson-repo {:published-before (java.time.LocalDateTime/now)}))

(defn- patch-progress!
  [send! {:keys [status site-wide-pct reading-done? newly-completed? reward-obj]}]
  (send! :html (lesson/status-badge status))
  (send! :html (lesson/progress-dock site-wide-pct))
  (when reading-done?
    (send! :signals {:readingDone true}))
  (when newly-completed?
    (send! :notification (if (pos? (or reward-obj 0))
                           (str "Lesson completed! +" reward-obj " OBJ")
                           "Lesson completed!"))))

(defn show-lesson
  [{:keys [render layout lesson-repo learning-progress-repo] :as deps} req]
  (let [lesson (repo/find-lesson-by-slug lesson-repo (get-in req [:path-params :lesson-slug]))
        user-id (get-in req [:session :user-id])]
    (cond
      (not (and lesson (= :published (publish/state lesson (java.time.LocalDateTime/now)))))
      {:status http-status/not-found
       :body (-> (lesson/not-found) layout render)}

      (and (nil? user-id) (not (:is-free lesson)))
      {:status http-status/see-other
       :headers {"Location" (str "/login?return_to="
                                 (java.net.URLEncoder/encode (str "/learn/" (:slug lesson)) "UTF-8"))}}

      :else
      {:status http-status/ok
       :body (let [content (published-content deps)
                   enabled-quiz (lp/enabled-quiz lesson)
                   latest-take (when (and user-id learning-progress-repo enabled-quiz)
                                 (progress-repo/find-latest-quiz-take learning-progress-repo user-id (:id lesson)))
                   quiz-state (when enabled-quiz
                                (lp/quiz-view-state enabled-quiz latest-take))
                   summary (lp/progress-summary {:progress-repo learning-progress-repo}
                                                {:user-id user-id
                                                 :lesson lesson
                                                 :published-lessons (:lessons content)
                                                 :latest-take latest-take})
                   page (-> (form-lesson deps lesson)
                            (merge (catalog/lesson-context lesson (:modules content)))
                            (assoc :read-minutes (lp/read-minutes (:content lesson))
                                   :signed-in? (some? user-id)
                                   :asset-url (:asset-url deps)
                                   :quiz-state quiz-state
                                   :lesson-status (:status summary)
                                   :site-wide-pct (:site-wide-pct summary)
                                   :reading-done? (:reading-done? summary)))]
               (-> page lesson/present layout render))})))

(defn- published-lesson-by-slug
  [lesson-repo slug]
  (let [lesson (repo/find-lesson-by-slug lesson-repo slug)]
    (when (and lesson (= :published (publish/state lesson (java.time.LocalDateTime/now))))
      lesson)))

(defn- patch-quiz-state!
  [send! slug quiz state]
  (send! :html (quiz-view/card {:slug slug :signed-in? true :quiz quiz :quiz-state state}))
  (send! :signals (cond-> {:quizAnswer ""}
                    (:question state) (assoc :quizQuestionId (str (:id (:question state)))))))

(defn check-quiz-answer
  [{:keys [lesson-repo learning-progress-repo] :as deps} req]
  (let [slug (get-in req [:path-params :lesson-slug])
        user-id (get-in req [:session :user-id])
        {:keys [quizQuestionId quizAnswer]} (web/get-signals req)
        lesson (published-lesson-by-slug lesson-repo slug)]
    (if-not lesson
      {:status http-status/not-found :body "Not found"}
      (let [[status state _] (lp/check-quiz-answer!
                              {:progress-repo learning-progress-repo}
                              {:user-id user-id
                               :lesson lesson
                               :question-id (some-> quizQuestionId parse-uuid)
                               :answer-id (some-> quizAnswer parse-uuid)})
            summary (when (= :ok status)
                      (lp/maybe-complete-lesson!
                       {:progress-repo learning-progress-repo}
                       {:user-id user-id
                        :lesson lesson
                        :published-lessons (published-lessons deps)
                        :latest-take {:id (:take-id state)}}))]
        (with-sse req
          (fn [send!]
            (when (= :ok status)
              (patch-quiz-state! send! slug (lp/enabled-quiz lesson) state)
              (patch-progress! send! summary))))))))

(defn reading-heartbeat
  [{:keys [lesson-repo learning-progress-repo] :as deps} req]
  (let [slug (get-in req [:path-params :lesson-slug])
        user-id (get-in req [:session :user-id])
        lesson (published-lesson-by-slug lesson-repo slug)]
    (if-not lesson
      {:status http-status/not-found :body "Not found"}
      (let [[status summary _] (lp/record-heartbeat!
                                {:progress-repo learning-progress-repo}
                                {:user-id user-id
                                 :lesson lesson
                                 :published-lessons (published-lessons deps)})]
        (with-sse req
          (fn [send!]
            (when (= :ok status)
              (patch-progress! send! summary))))))))

(defn next-quiz-question
  [{:keys [lesson-repo learning-progress-repo]} req]
  (let [slug (get-in req [:path-params :lesson-slug])
        user-id (get-in req [:session :user-id])
        lesson (published-lesson-by-slug lesson-repo slug)]
    (if-not lesson
      {:status http-status/not-found :body "Not found"}
      (let [[status state _] (lp/next-quiz-question
                              {:progress-repo learning-progress-repo}
                              {:user-id user-id :lesson lesson})]
        (with-sse req
          (fn [send!]
            (when (= :ok status)
              (patch-quiz-state! send! slug (lp/enabled-quiz lesson) state))))))))

(defn retake-quiz
  [{:keys [lesson-repo learning-progress-repo]} req]
  (let [slug (get-in req [:path-params :lesson-slug])
        user-id (get-in req [:session :user-id])
        lesson (published-lesson-by-slug lesson-repo slug)]
    (if-not lesson
      {:status http-status/not-found :body "Not found"}
      (let [[status state _] (lp/retake-quiz!
                              {:progress-repo learning-progress-repo}
                              {:user-id user-id :lesson lesson})]
        (with-sse req
          (fn [send!]
            (when (= :ok status)
              (patch-quiz-state! send! slug (lp/enabled-quiz lesson) state))))))))

(def ^:private lessons-per-page 5)

(defn- valid-page
  [raw pages]
  (let [page (or (some-> raw parse-long) 1)]
    (max 1 (min page pages))))

(defn- notice
  [{:keys [saved deleted error]}]
  (cond
    (seq error) error
    (= "1" saved) "Saved"
    (= "1" deleted) "Deleted"))

(defn- with-state
  [lessons]
  (let [now (java.time.LocalDateTime/now)]
    (map #(assoc % :state (publish/state % now)) lessons)))

(defn show-admin-studio
  ([deps req] (show-admin-studio deps req http-status/ok {}))
  ([{:keys [render layout asset-url lesson-repo module-repo curriculum-repo topic-suggestion-repo]} req status extra]
   (let [lesson-count (or (repo/count-lessons lesson-repo) 0)
         pages (max 1 (long (Math/ceil (/ lesson-count lessons-per-page))))
         page (valid-page (get-in req [:params :page]) pages)
         lessons (repo/list-lessons lesson-repo {:limit lessons-per-page
                                                 :offset (* (dec page) lessons-per-page)})
         found-in (mr/module-titles-by-lesson module-repo (map :id lessons))
         curriculum-count (or (cr/count-curricula curriculum-repo) 0)
         curricula-pages (max 1 (long (Math/ceil (/ curriculum-count lessons-per-page))))
         curricula-page (valid-page (get-in req [:params :curricula-page]) curricula-pages)
         topic-suggestions (second (list-suggestions/list-topic-suggestions-use-case
                                    {:topic-suggestion-repo topic-suggestion-repo}))
         with-thumb (fn [items]
                      (map #(assoc % :thumbnail-url (some-> % :thumbnail-key asset-url)) items))]
     {:status status
      :body (-> (admin-studio/present
                  (merge
                   {:lessons (map #(assoc % :found-in (get found-in (:id %))) (with-state lessons))
                    :page page :pages pages :lesson-count lesson-count
                    :modules (with-thumb (with-state (mr/list-modules module-repo {})))
                    :module-count (or (mr/count-modules module-repo) 0)
                    :curricula (with-thumb (with-state (cr/list-curricula curriculum-repo
                                                                           {:limit lessons-per-page
                                                                            :offset (* (dec curricula-page) lessons-per-page)})))
                    :curricula-page curricula-page :curricula-pages curricula-pages
                    :curriculum-count curriculum-count
                    :topic-suggestions topic-suggestions
                    :notice (notice (:params req))}
                   extra))
                 layout render)})))

(defn- empty-lesson
  []
  {:title "" :slug "" :summary "" :topics [] :content "" :reward-obj 0 :is-free false})

(defn- lesson-url
  [lesson]
  (str "/learn/admin/lesson/" (:id lesson) "/edit"))

(defn- lesson-form-page
  [{:keys [layout render]} model]
  {:body (-> (lesson-form/present model) layout render)})

(defn- media-command
  [{:keys [asset-key]} params]
  (let [thumbnail (some-> (get params :thumbnail-url) not-empty asset-key)
        video (some-> (get params :video-source) not-empty)
        video-key (some-> video asset-key)
        stored? (and video-key (not= video video-key))]
    {:thumbnail-key thumbnail
     :video-url (when-not stored? video)
     :video-key (when stored? video-key)}))

(defn- publish-at-for
  [existing params]
  (publish/publish-at-for params existing (java.time.LocalDateTime/now)))

(defn- lesson-publish-at
  [{:keys [lesson-repo]} params id]
  (publish-at-for (:publish-at (when id (repo/find-lesson-by-id lesson-repo id))) params))

(defn- staged-media
  [stage]
  (cond-> {}
    (get-in stage [:files :thumbnail]) (assoc :thumbnail :thumbnail)
    (get-in stage [:files :video]) (assoc :video :video)))

(defn- staged-import-lesson
  [stage]
  (merge (empty-lesson)
         (select-keys (:values stage) [:title :slug :summary :topics :content :quiz])))

(defn new-lesson
  [{:keys [galt-url staged-import-store] :as deps} req]
  (if-let [token (some-> (get-in req [:query-params "import"]) str not-empty)]
    (if-let [stage (when staged-import-store
                     (when-let [stage (staged-store/find-stage staged-import-store token
                                                                (get-in req [:session :user-id]))]
                       (when (= :lesson (:kind stage)) stage)))]
      (assoc (lesson-form-page deps {:lesson (staged-import-lesson stage)
                                     :staged-media (staged-media stage)
                                     :errors []
                                     :warnings (:warnings stage)
                                     :import-token token
                                     :root-url galt-url :mode :new})
             :status http-status/ok)
      {:status http-status/not-found :body "Import not found or expired."})
    (assoc (lesson-form-page deps {:lesson (empty-lesson) :errors []
                                   :root-url galt-url :mode :new})
           :status http-status/ok)))

(defn- upload-staged-file
  [{:keys [upload-asset-use-case]} user-id file module]
  (upload-asset-use-case {:file {:filename (:filename file)
                                 :content-type (:content-type file)
                                 :size (:size file)
                                 :tempfile (:tempfile file)}
                          :visibility :public
                          :owner-user-id user-id
                          :module module}))

(defn- cleanup-new-assets!
  [{:keys [file-storage asset-repo]} results]
  (doseq [result results
          :when (and result (not (:deduplicated? result)))]
    (when-let [delete-object (:delete-object file-storage)]
      (delete-object (:key result)))
    (when (and asset-repo (:asset result))
      (asset-repo/delete-asset asset-repo (:id (:asset result))))))

(defn- uploaded-asset-params
  [uploaded-keys]
  (let [images (into {}
                     (keep (fn [[slot key]]
                             (when (and (vector? slot) (= :image (first slot)))
                               [(second slot) key])))
                     uploaded-keys)]
    (cond-> {}
      (contains? uploaded-keys :thumbnail) (assoc :thumbnail-key (:thumbnail uploaded-keys))
      (contains? uploaded-keys :video) (assoc :video-key (:video uploaded-keys)
                                              :video-url nil)
      (seq images) (assoc :markdown-images images))))

(defn- upload-staged-assets
  [deps user-id stage {:keys [thumbnail? video?]}]
  (let [files (:files stage)
        image-plan (for [[source file-key] (sort-by key (:markdown-images stage))
                         :let [file (get files file-key)]
                         :when file]
                     {:slot [:image source] :file file :module "image"})
        plan (cond-> []
               (and thumbnail? (get files :thumbnail))
               (conj {:slot :thumbnail :file (get files :thumbnail) :module "thumbnail"})
               (and video? (get files :video))
               (conj {:slot :video :file (get files :video) :module "video"})
               (seq image-plan) (into image-plan))]
    (loop [remaining plan uploaded [] uploaded-keys {}]
      (if-let [{:keys [slot file module]} (first remaining)]
        (let [[status result errors] (upload-staged-file deps user-id file module)]
          (if (= :error status)
            {:status :error :errors errors :results uploaded}
            (recur (rest remaining)
                   (conj uploaded result)
                   (assoc uploaded-keys slot (:key result)))))
        {:status :ok :results uploaded :keys uploaded-keys}))))

(defn- string-param
  [params k]
  (str (or (get params k) (get params (name k)) "")))

(defn- imported-lesson-error-page
  [{:keys [galt-url] :as deps} lesson errors opts]
  (assoc (lesson-form-page deps (merge {:lesson (form-lesson deps lesson)
                                        :errors errors
                                        :root-url galt-url
                                        :mode :new}
                                       opts))
         :status http-status/unprocessable-entity))

(defn- staged-lesson-selection
  [params stage token]
  (let [staged-thumb-url (lesson-form/staged-file-url token :thumbnail)
        staged-video-url (lesson-form/staged-file-url token :video)
        staged-thumb? (and (= (string-param params :thumbnail-url) staged-thumb-url)
                           (some? (get-in stage [:files :thumbnail])))
        staged-video? (and (= (string-param params :video-source) staged-video-url)
                           (some? (get-in stage [:files :video])))]
    {:staged-thumb? staged-thumb?
     :staged-video? staged-video?
     :staged-media (cond-> {}
                     staged-thumb? (assoc :thumbnail :thumbnail)
                     staged-video? (assoc :video :video))
     :cleaned-params (cond-> params
                       staged-thumb? (dissoc :thumbnail-url "thumbnail-url")
                       staged-video? (dissoc :video-source "video-source"))}))

(defn- save-claimed-lesson
  [{:keys [lesson-repo staged-import-store] :as deps}
   user-id claimed base-params publish-at form-opts command selection]
  (let [{:keys [staged-thumb? staged-video?]} selection
        uploaded (upload-staged-assets deps user-id claimed
                                       {:thumbnail? staged-thumb?
                                        :video? staged-video?})]
    (if (= :error (:status uploaded))
      (do
        (cleanup-new-assets! deps (:results uploaded))
        (staged-store/restore-stage! staged-import-store claimed)
        (imported-lesson-error-page deps command (:errors uploaded)
                                    (assoc form-opts :publish-at publish-at)))
      (let [final-params (merge base-params (uploaded-asset-params (:keys uploaded)))
            [status lesson create-errors] (lesson-command/create-lesson
                                           {:lesson-repo lesson-repo :gen-uuid (:gen-uuid deps)}
                                           final-params publish-at)]
        (if (= :ok status)
          (do
            (staged-store/delete-stage-files! staged-import-store claimed)
            {:status http-status/see-other
             :headers {"Location" (str (lesson-url lesson) "?saved=1")}})
          (do
            (cleanup-new-assets! deps (:results uploaded))
            (staged-store/restore-stage! staged-import-store claimed)
            (imported-lesson-error-page deps command create-errors
                                        (assoc form-opts :publish-at publish-at))))))))

(defn- create-imported-lesson
  [{:keys [lesson-repo staged-import-store] :as deps} req params token]
  (let [user-id (get-in req [:session :user-id])
        stage (when staged-import-store
                (staged-store/find-stage staged-import-store token user-id))]
    (if-not (and stage (= :lesson (:kind stage)))
      {:status http-status/not-found :body "Import not found or expired."}
      (let [selection (staged-lesson-selection params stage token)
            {:keys [staged-media cleaned-params]} selection
            base-params (merge cleaned-params (media-command deps cleaned-params))
            form-opts {:warnings (:warnings stage)
                       :import-token token
                       :staged-media staged-media}
            [timing publish-at publish-errors] (lesson-publish-at deps base-params nil)
            command (lesson-command/parse-form base-params)
            validation-errors (when (= :ok timing)
                                (lesson-command/validate-command lesson-repo command))]
        (cond
          (= :error timing)
          (imported-lesson-error-page deps command publish-errors
                                      (assoc form-opts :publish-at publish-at))

          (seq validation-errors)
          (imported-lesson-error-page deps command validation-errors form-opts)

          :else
          (if-let [claimed (staged-store/claim-stage! staged-import-store token user-id)]
            (save-claimed-lesson deps user-id claimed base-params publish-at
                                 form-opts command selection)
            (imported-lesson-error-page deps command
                                        ["This import has expired or was already used. Start a new import."]
                                        form-opts)))))))

(defn create-lesson
  [{:keys [lesson-repo gen-uuid galt-url] :as deps} req]
  (let [raw-params (:params req)
        token (some-> (or (:import-token raw-params) (get raw-params "import-token"))
                      str not-empty)]
    (if token
      (create-imported-lesson deps req raw-params token)
      (let [params (merge raw-params (media-command deps raw-params))
            [status publish-at errors] (lesson-publish-at deps params nil)]
        (if (= :error status)
          (assoc (lesson-form-page deps {:lesson (form-lesson deps (lesson-command/parse-form params))
                                         :errors errors
                                         :root-url galt-url
                                         :mode :new})
                 :status http-status/unprocessable-entity)
          (let [[status lesson errors] (lesson-command/create-lesson
                                         {:lesson-repo lesson-repo :gen-uuid gen-uuid}
                                         params
                                         publish-at)]
            (if (= :ok status)
              {:status http-status/see-other :headers {"Location" (str (lesson-url lesson) "?saved=1")}}
              (assoc (lesson-form-page deps {:lesson (form-lesson deps (lesson-command/parse-form params))
                                             :errors errors
                                             :root-url galt-url
                                             :mode :new
                                             :publish-at publish-at})
                     :status http-status/unprocessable-entity))))))))

(defn edit-lesson
  [{:keys [lesson-repo galt-url] :as deps} req]
  (if-let [lesson (repo/find-lesson-by-id lesson-repo (parse-uuid (get-in req [:path-params :id])))]
    (assoc (lesson-form-page deps {:lesson (form-lesson deps lesson) :errors []
                                   :root-url galt-url :mode :edit
                                   :publish-at (:publish-at lesson)
                                   :saved? (= "1" (get-in req [:params :saved]))})
           :status http-status/ok)
    {:status http-status/not-found :body "Lesson not found"}))

(defn update-lesson
  [{:keys [lesson-repo galt-url] :as deps} req]
  (let [id (parse-uuid (get-in req [:path-params :id]))
        params (merge (:params req) (media-command deps (:params req)))
        [status publish-at errors] (lesson-publish-at deps params id)]
    (if (= :error status)
      (assoc (lesson-form-page deps {:lesson (form-lesson deps (assoc (lesson-command/parse-form params) :id id))
                                     :errors errors
                                     :root-url galt-url
                                     :mode :edit})
             :status http-status/unprocessable-entity)
      (let [[status _ errors] (lesson-command/update-lesson {:lesson-repo lesson-repo} (assoc params :id id) publish-at)]
        (if (= :ok status)
          {:status http-status/see-other :headers {"Location" (str (lesson-url {:id id}) "?saved=1")}}
          (assoc (lesson-form-page deps {:lesson (form-lesson deps (assoc (lesson-command/parse-form params) :id id))
                                         :errors errors
                                         :root-url galt-url
                                         :mode :edit
                                         :publish-at publish-at})
                 :status http-status/unprocessable-entity))))))

(defn- slug-status
  [title]
  (when title
    (str "Already used by " title ".")))

(defn- slug-check-response
  [signals title-by-slug]
  (let [{:keys [title slug slugEdited]} signals
        slug (cond
               (and (not slugEdited) (seq (str title))) (slug/slug-from-title title)
               (seq (str slug)) (str/trim slug)
               :else "")]
    {:status http-status/ok
     :headers {"Content-Type" "application/json"}
     :body (web/->json {:slug slug
                        :slugStatus (or (slug-status (title-by-slug slug)) "")})}))

(defn slug-check
  [{:keys [lesson-repo]} req]
  (slug-check-response (web/get-signals req)
                       #(repo/find-lesson-title-by-slug lesson-repo %)))

(defn module-slug-check
  [{:keys [module-repo]} req]
  (slug-check-response (web/get-signals req)
                       #(mr/find-module-title-by-slug module-repo %)))

(defn curriculum-slug-check
  [{:keys [curriculum-repo]} req]
  (slug-check-response (web/get-signals req)
                       #(cr/find-curriculum-title-by-slug curriculum-repo %)))

(defn search-topics
  [{:keys [topic-repo]} req]
  (let [signals (web/get-signals req)
        text (topics/normalize-name (get signals :topicInput))
        chosen (topics/normalize (get signals :topics))]
    {:status http-status/ok
     :headers {"Content-Type" "application/json"}
     :body (web/->json {:matches (if text
                                   (vec (topic-repo/search-topics topic-repo text chosen))
                                   [])})}))

(defn- uploaded-package-files
  [req]
  (let [raw (or (get-in req [:multipart-params "package-files"])
                (get-in req [:params :package-files])
                (get-in req [:params "package-files"]))]
    (vec (cond
           (nil? raw) []
           (sequential? raw) raw
           :else [raw]))))

(defn- package-name-param
  [req]
  (some-> (or (get-in req [:multipart-params "package-name"])
              (get-in req [:params :package-name])
              (get-in req [:params "package-name"]))
          str str/trim not-empty))

(defn- staged-asset-entry
  [descriptor file]
  {:path (:path descriptor)
   :filename (last (str/split (:path descriptor) #"/"))
   :content-type (:content-type descriptor)
   :size (:size descriptor)
   :bytes (:bytes file)})

(defn- uploaded-package-zip
  [req]
  (or (get-in req [:multipart-params "package-zip"])
      (get-in req [:params :package-zip])
      (get-in req [:params "package-zip"])))

(defn- import-source
  [req]
  (some-> (or (get-in req [:params :source])
              (get-in req [:params "source"])
              (get-in req [:multipart-params "source"]))
          str str/trim not-empty
          keyword))

(defn- staged-asset-files
  [package result]
  (let [package-files (:files package)
        entry (fn [descriptor]
                (when-let [file (get package-files (:path descriptor))]
                  (staged-asset-entry descriptor file)))
        assets (:assets result)
        thumbnail-entry (some-> (get-in assets [:thumbnail]) entry)
        video-entry (some-> (get-in assets [:video]) entry)
        image-entries (mapv (fn [[idx [source descriptor]]]
                              {:source source
                               :key (keyword (str "image-" idx))
                               :descriptor descriptor})
                            (map-indexed vector (sort-by key (:markdown-images assets))))]
    (reduce (fn [staged {:keys [source key descriptor]}]
              (if-let [file-entry (entry descriptor)]
                (-> staged
                    (assoc-in [:files key] file-entry)
                    (assoc-in [:markdown-images source] key))
                staged))
            {:files (cond-> {}
                      thumbnail-entry (assoc :thumbnail thumbnail-entry)
                      video-entry (assoc :video video-entry))
             :markdown-images {}}
            image-entries)))

(def ^:private kind-config
  {:lesson {:path "/learn/admin/lesson"
            :title-by-slug (fn [{:keys [lesson-repo]} slug]
                             (when lesson-repo
                               (repo/find-lesson-title-by-slug lesson-repo slug)))
            :find-by-slug (fn [{:keys [lesson-repo]} slug]
                            (when lesson-repo
                              (repo/find-lesson-by-slug lesson-repo slug)))}
   :module {:path "/learn/admin/module"
            :title-by-slug (fn [{:keys [module-repo]} slug]
                             (when module-repo
                               (mr/find-module-title-by-slug module-repo slug)))
            :find-by-slug (fn [{:keys [module-repo]} slug]
                            (when module-repo
                              (mr/find-module-by-slug module-repo slug)))}
   :curriculum {:path "/learn/admin/curriculum"
                :title-by-slug (fn [{:keys [curriculum-repo]} slug]
                                 (when curriculum-repo
                                   (cr/find-curriculum-title-by-slug curriculum-repo slug)))
                :find-by-slug (fn [{:keys [curriculum-repo]} slug]
                                (when curriculum-repo
                                  (cr/find-curriculum-by-slug curriculum-repo slug)))}})

(defn- github-url-param
  [req]
  (some-> (or (get-in req [:params :github-url])
              (get-in req [:params "github-url"])
              (get-in req [:multipart-params "github-url"])
              (get-in req [:multipart-params :github-url]))
          str str/trim not-empty))

(defn- import-error-page
  [deps req kind source github-url errors]
  (show-admin-studio deps req http-status/unprocessable-entity
                     (cond-> {:import-errors errors
                              :import-open? true
                              :import-kind (name kind)
                              :import-source (name source)}
                       github-url (assoc :import-github-url github-url))))

(defn- read-import-source-package
  [{:keys [github-client] :as _deps} req source upload-config]
  (case source
    :zip
    {:package (package-source/read-zip-package (uploaded-package-zip req))}

    :github
    (if github-client
      (let [[status package errors]
            (github-import/fetch-package github-client (or (github-url-param req) "") upload-config)]
        (if (= :ok status)
          {:package package}
          {:package nil
           :errors errors}))
      {:package nil
       :errors ["GitHub import is not available. Try again later or upload the folder instead."]})

    {:package (package-source/read-folder-package (package-name-param req)
                                                  (uploaded-package-files req))}))

(defn- content-slug-title
  [kind deps name]
  (when-let [config (get kind-config kind)]
    ((:title-by-slug config) deps name)))

(defn- import-form-path
  [kind]
  (str (get-in kind-config [kind :path] "/learn/admin/lesson") "/new"))

(defn import-package
  [{:keys [topic-repo upload-config staged-import-store] :as deps} req]
  (let [kind (keyword (or (get-in req [:params :kind])
                          (get-in req [:params "kind"])
                          (get-in req [:multipart-params "kind"])
                          "lesson"))
        source (or (import-source req)
                   (cond
                     (uploaded-package-zip req) :zip
                     (github-url-param req) :github
                     :else :folder))
        github-url (when (= :github source) (github-url-param req))
        {:keys [package errors]} (read-import-source-package deps req source upload-config)
        source-errors (vec (concat errors (:errors package)))]
    (if (seq source-errors)
      (import-error-page deps req kind source github-url source-errors)
      (let [lookups {:upload-config upload-config
                     :slug-taken-by (when-let [slug-title (content-slug-title kind deps (:name package))]
                                      {:title slug-title})
                     :find-existing-topics (when topic-repo
                                             (fn [names]
                                               (topic-repo/find-existing-topics topic-repo names)))
                     :find-lesson-by-slug (fn [slug]
                                            ((:find-by-slug (get kind-config :lesson)) deps slug))
                     :find-module-by-slug (fn [slug]
                                            ((:find-by-slug (get kind-config :module)) deps slug))}
            [status result validation-errors] (package-import/validate-package package kind lookups)]
        (if (= :error status)
          (import-error-page deps req kind source github-url validation-errors)
          (let [staged-files (staged-asset-files package result)
                stage (staged-store/create-stage!
                       staged-import-store
                       (get-in req [:session :user-id])
                       {:kind kind
                        :values (:values result)
                        :warnings (:warnings result)
                        :references (:references result)
                        :files (:files staged-files)
                        :markdown-images (:markdown-images staged-files)})]
            {:status http-status/see-other
             :headers {"Location" (str (import-form-path kind) "?import="
                                       (java.net.URLEncoder/encode (:token stage) "UTF-8"))}}))))))

(defn staged-file
  [{:keys [staged-import-store]} req]
  (let [token (get-in req [:path-params :token])
        file-key (keyword (get-in req [:path-params :file]))
        stage (when staged-import-store
                (staged-store/find-stage staged-import-store token
                                         (get-in req [:session :user-id])))
        file (get-in stage [:files file-key])]
    (if-let [tempfile (:tempfile file)]
      {:status http-status/ok
       :headers {"Content-Type" (or (:content-type file) "application/octet-stream")
                 "Cache-Control" "private, no-store"}
       :body (Files/readAllBytes (.toPath ^File tempfile))}
      {:status http-status/not-found :body "Not found"})))

(defn discard-import
  [{:keys [staged-import-store]} req]
  (when staged-import-store
    (staged-store/discard-stage! staged-import-store
                                 (get-in req [:path-params :token])
                                 (get-in req [:session :user-id])))
  {:status http-status/see-other :headers {"Location" "/learn/admin"}})

(defn suggest-topic
  [{:keys [topic-suggestion-repo gen-uuid]} req]
  (let [{:keys [title description]} (web/get-signals req)
        [status _ errors] (save-topic-suggestion/save-topic-suggestion-use-case
                           {:topic-suggestion-repo topic-suggestion-repo
                            :gen-uuid gen-uuid}
                           {:title title
                            :description description
                            :user-id (get-in req [:session :user-id])})]
    (with-sse req
      (fn [send!]
        (if (= :ok status)
          (send! :signals {:title "" :description ""
                           :titleError "" :descriptionError ""
                           :suggestionSent true})
          (send! :signals {:titleError (or (:title errors) "")
                           :descriptionError (or (:description errors) "")}))))))

(defn dismiss-topic-suggestion
  [{:keys [topic-suggestion-repo]} req]
  (dismiss-suggestion/dismiss-topic-suggestion-use-case
   {:topic-suggestion-repo topic-suggestion-repo}
   (parse-uuid (get-in req [:path-params :id])))
  {:status http-status/see-other
   :headers {"Location" "/learn/admin?deleted=1"}})

(defn publish-lesson
  [{:keys [lesson-repo] :as deps} req]
  (let [id (parse-uuid (get-in req [:path-params :id]))
        [status publish-at errors] (lesson-publish-at deps (:params req) id)]
    (if (= :ok status)
      (do
        (repo/update-lesson lesson-repo id {:publish-at publish-at})
        {:status http-status/see-other :headers {"Location" "/learn/admin?saved=1"}})
      {:status http-status/see-other
       :headers {"Location" (str "/learn/admin?error="
                                 (java.net.URLEncoder/encode (first errors) "UTF-8"))}})))

(defn unpublish-lesson
  [{:keys [lesson-repo]} req]
  (repo/update-lesson lesson-repo (parse-uuid (get-in req [:path-params :id]))
                      {:publish-at nil})
  {:status http-status/see-other :headers {"Location" "/learn/admin?saved=1"}})

(defn delete-lesson
  [{:keys [lesson-repo]} req]
  (repo/delete-lesson lesson-repo (parse-uuid (get-in req [:path-params :id])))
  {:status http-status/see-other :headers {"Location" "/learn/admin?deleted=1"}})

(defn preview-lesson
  [{:keys [lesson-repo layout render] :as deps} req]
  (if-let [lesson (repo/find-lesson-by-id lesson-repo (parse-uuid (get-in req [:path-params :id])))]
    {:status http-status/ok
     :body (-> (preview/present {:lesson (form-lesson deps lesson)
                                 :state (publish/state lesson (java.time.LocalDateTime/now))
                                 :asset-url (:asset-url deps)})
               layout render)}
    {:status http-status/not-found :body "Lesson not found"}))

(def ^:private content-kinds
  {:module {:noun "Module"
            :path "/learn/admin/module"
            :create content-command/create-module
            :update content-command/update-module
            :list (fn [deps] (repo/list-lessons (:lesson-repo deps) {:limit 500 :offset 0}))
            :child-ids :lesson-ids
            :child-find (fn [deps ids] (keep #(repo/find-lesson-by-id (:lesson-repo deps) %) ids))}
   :curriculum {:noun "Curriculum"
                :path "/learn/admin/curriculum"
                :create content-command/create-curriculum
                :update content-command/update-curriculum
                :list (fn [deps] (mr/list-modules (:module-repo deps) {}))
                :child-ids :module-ids
                :child-find (fn [deps ids] (keep #(mr/find-module-by-id (:module-repo deps) %) ids))}})

(defn- content-repo
  [kind deps]
  (if (= kind :module) (:module-repo deps) (:curriculum-repo deps)))

(defn- find-content
  [kind deps id]
  ((if (= kind :module) mr/find-module-by-id cr/find-curriculum-by-id) (content-repo kind deps) id))

(defn- delete-content-row
  [kind deps id]
  ((if (= kind :module) mr/delete-module cr/delete-curriculum) (content-repo kind deps) id))

(defn- save-content
  [kind deps id attrs child-ids]
  ((if (= kind :module) mr/update-module cr/update-curriculum)
   (content-repo kind deps) id attrs child-ids))

(defn- form-model
  [kind deps item errors opts]
  (let [{:keys [child-ids child-find list]} (content-kinds kind)
        item (if (or (:import? opts) (seq (:topics item)))
               item
               (assoc item :topics (content-command/top-topics (child-find deps (get item child-ids)))))
        item (cond-> item
               (:thumbnail-key item)
               (assoc :thumbnail-url ((:asset-url deps) (:thumbnail-key item))))]
    (assoc opts
           :kind kind
           :item item
           :errors errors
           :selected (let [ids (get item child-ids)]
                       (mapv #(or (when (uuid? %) %) (parse-uuid (str %)) %)
                             (cond (nil? ids) [] (coll? ids) ids :else [ids])))
           :items (list deps))))

(defn- empty-content
  []
  {:title "" :slug "" :summary "" :topics [] :content ""})

(defn- content-page
  [{:keys [layout render]} model]
  {:body (-> (content-form/present model) layout render)})

(defn- create-content-form
  [kind deps _req]
  (assoc (content-page deps (form-model kind deps (empty-content) [] {:mode :new}))
         :status http-status/ok))

(defn- edit-content
  [kind deps req]
  (let [{:keys [noun]} (content-kinds kind)
        id (parse-uuid (get-in req [:path-params :id]))]
    (if-let [item (find-content kind deps id)]
      (assoc (content-page deps (form-model kind deps item []
                                            {:mode :edit :saved? (= "1" (get-in req [:params :saved]))}))
             :status http-status/ok)
      {:status http-status/not-found :body (str noun " not found")})))

(defn- staged-import-content
  [kind stage]
  (let [values (:values stage)
        references (:references stage)]
    (merge (empty-content)
           (select-keys values [:title :slug :summary :topics :content])
           (when (= kind :module)
             {:lesson-ids (vec (or (:lesson-ids references) []))})
           (when (= kind :curriculum)
             {:module-ids (vec (or (:module-ids references) []))}))))

(defn- content-slug-conflict
  [kind deps slug]
  (when-let [other (when-let [config (get kind-config kind)]
                     ((:find-by-slug config) deps slug))]
    {:title (:title other)}))

(defn- submitted-content-item
  [kind params parsed]
  (let [{:keys [child-ids]} (content-kinds kind)]
    (assoc parsed
           child-ids
           (content-command/ordered-ids params child-ids
                                        (if (= kind :module) :lesson-order :module-order)))))

(defn- imported-content-error-page
  [{:keys [galt-url] :as deps} kind item errors opts]
  (assoc (content-page deps (form-model kind deps item errors
                                        (merge {:mode :new :import? true :root-url galt-url}
                                               opts)))
         :status http-status/unprocessable-entity))

(defn- staged-content-context
  [kind deps params token stage]
  (let [staged-url (lesson-form/staged-file-url token :thumbnail)
        thumbnail-url (str (or (:thumbnail-url params) (get params "thumbnail-url") ""))
        staged-selected? (= thumbnail-url staged-url)
        thumbnail-file (get-in stage [:files :thumbnail])
        media (if staged-selected?
                (media-command deps (assoc params :thumbnail-url nil))
                (media-command deps params))
        base-params (merge params media)
        form-opts {:warnings (:warnings stage)
                   :import-token token
                   :staged-media (when (and staged-selected? thumbnail-file)
                                   {:thumbnail :thumbnail})}
        [timing publish-at publish-errors] (publish-at-for nil base-params)
        parsed (content-command/parse-form base-params)
        item (cond-> (submitted-content-item kind base-params parsed)
               (= :ok timing) (assoc :publish-at publish-at))]
    {:staged-selected? staged-selected?
     :thumbnail-file thumbnail-file
     :base-params base-params
     :form-opts form-opts
     :timing timing
     :publish-at publish-at
     :publish-errors publish-errors
     :parsed parsed
     :item item}))

(defn- save-claimed-content
  [{:keys [staged-import-store] :as deps} kind user-id claimed
   {:keys [staged-selected? thumbnail-file base-params publish-at form-opts item]}]
  (let [[upload-status upload-result upload-errors]
        (if (and staged-selected? thumbnail-file)
          (upload-staged-file deps user-id thumbnail-file "thumbnail")
          [:ok nil nil])]
    (if (= :error upload-status)
      (do
        (staged-store/restore-stage! staged-import-store claimed)
        (imported-content-error-page deps kind item upload-errors form-opts))
      (let [final-params (cond-> base-params
                           staged-selected? (assoc :thumbnail-key (some-> upload-result :key)))
            {:keys [create path]} (content-kinds kind)
            [status created create-errors] (create deps final-params publish-at)]
        (if (= :ok status)
          (do
            (staged-store/delete-stage-files! staged-import-store claimed)
            {:status http-status/see-other
             :headers {"Location" (str path "/" (:id created) "/edit?saved=1")}})
          (do
            (cleanup-new-assets! deps [upload-result])
            (staged-store/restore-stage! staged-import-store claimed)
            (imported-content-error-page deps kind item create-errors form-opts)))))))

(defn- create-imported-content
  [kind deps req params token]
  (let [user-id (get-in req [:session :user-id])
        stage (when (:staged-import-store deps)
                (staged-store/find-stage (:staged-import-store deps) token user-id))]
    (if-not (and stage (= kind (:kind stage)))
      {:status http-status/not-found :body "Import not found or expired."}
      (let [{:keys [timing publish-errors parsed item form-opts] :as ctx}
            (staged-content-context kind deps params token stage)]
        (if (= :error timing)
          (imported-content-error-page deps kind item publish-errors form-opts)
          (let [errors (content-command/validate
                        parsed {:slug-taken-by (content-slug-conflict kind deps (:slug parsed))})]
            (if (seq errors)
              (imported-content-error-page deps kind item errors form-opts)
              (if-let [claimed (staged-store/claim-stage! (:staged-import-store deps) token user-id)]
                (save-claimed-content deps kind user-id claimed ctx)
                (imported-content-error-page
                 deps kind item
                 ["This import has expired or was already used. Start a new import."]
                 form-opts)))))))))

(defn- create-content
  [kind deps req]
  (let [{:keys [create path]} (content-kinds kind)
        raw-params (:params req)
        token (some-> (or (:import-token raw-params) (get raw-params "import-token"))
                      str not-empty)]
    (if token
      (create-imported-content kind deps req raw-params token)
      (let [params (merge raw-params (media-command deps raw-params))
            [timing publish-at publish-errors] (publish-at-for nil params)
            [status item errors] (if (= :ok timing)
                                   (create deps params publish-at)
                                   [:error nil publish-errors])]
        (if (= :ok status)
          {:status http-status/see-other
           :headers {"Location" (str path "/" (:id item) "/edit?saved=1")}}
          (assoc (content-page deps (form-model kind deps (cond-> (merge (content-command/parse-form params)
                                                                         (select-keys params [:lesson-ids :module-ids]))
                                                            (= :ok timing) (assoc :publish-at publish-at))
                                                errors {:mode :new}))
                 :status http-status/unprocessable-entity))))))

(defn- update-content
  [kind deps req]
  (let [{:keys [noun update path]} (content-kinds kind)
        id (parse-uuid (get-in req [:path-params :id]))
        existing (find-content kind deps id)
        params (merge (:params req) (media-command deps (:params req)))]
    (cond
      (nil? existing)
      {:status http-status/not-found :body (str noun " not found")}

      :else
      (let [[timing publish-at publish-errors] (publish-at-for (:publish-at existing) params)
            [status _item errors] (if (= :ok timing)
                                   (update deps id params publish-at)
                                   [:error nil publish-errors])]
        (if (= :ok status)
          {:status http-status/see-other :headers {"Location" (str path "/" id "/edit?saved=1")}}
          (assoc (content-page deps (form-model kind deps (cond-> (assoc (merge (content-command/parse-form params)
                                                                                (select-keys params [:lesson-ids :module-ids]))
                                                                         :id id)
                                                            (= :ok timing) (assoc :publish-at publish-at))
                                                errors {:mode :edit}))
                 :status http-status/unprocessable-entity))))))

(defn- publish-content
  [kind deps req]
  (let [id (parse-uuid (get-in req [:path-params :id]))
        existing (find-content kind deps id)
        [timing publish-at errors] (publish-at-for (:publish-at existing) (:params req))]
    (cond
      (nil? existing)
      {:status http-status/not-found :body "Not found"}

      (= :error timing)
      {:status http-status/see-other
       :headers {"Location" (str "/learn/admin?error=" (java.net.URLEncoder/encode (first errors) "UTF-8"))}}

      :else
      (do
        (save-content kind deps id (assoc (dissoc existing :topics) :publish-at publish-at)
                      (get existing (:child-ids (content-kinds kind))))
        {:status http-status/see-other :headers {"Location" "/learn/admin?saved=1"}}))))

(defn- unpublish-content
  [kind deps req]
  (let [id (parse-uuid (get-in req [:path-params :id]))
        existing (find-content kind deps id)]
    (when existing
      (save-content kind deps id (assoc (dissoc existing :topics) :publish-at nil)
                    (get existing (:child-ids (content-kinds kind)))))
    {:status http-status/see-other :headers {"Location" "/learn/admin?saved=1"}}))

(defn- delete-content
  [kind deps req]
  (delete-content-row kind deps (parse-uuid (get-in req [:path-params :id])))
  {:status http-status/see-other :headers {"Location" "/learn/admin?deleted=1"}})

(defn- new-content
  [kind deps req]
  (if-let [token (some-> (get-in req [:query-params "import"]) str not-empty)]
    (let [stage (when-let [store (:staged-import-store deps)]
                  (staged-store/find-stage store token (get-in req [:session :user-id])))]
      (if (and stage (= kind (:kind stage)))
        (assoc (content-page deps (form-model kind deps
                                              (staged-import-content kind stage)
                                              []
                                              {:mode :new
                                               :warnings (:warnings stage)
                                               :import-token token
                                               :staged-media (staged-media stage)
                                               :import? true}))
               :status http-status/ok)
        {:status http-status/not-found :body "Import not found or expired."}))
    (create-content-form kind deps req)))

(defn new-module [deps req] (new-content :module deps req))
(defn create-module [deps req] (create-content :module deps req))
(defn edit-module [deps req] (edit-content :module deps req))
(defn update-module [deps req] (update-content :module deps req))
(defn publish-module [deps req] (publish-content :module deps req))
(defn unpublish-module [deps req] (unpublish-content :module deps req))
(defn delete-module [deps req] (delete-content :module deps req))

(defn new-curriculum [deps req] (new-content :curriculum deps req))
(defn create-curriculum [deps req] (create-content :curriculum deps req))
(defn edit-curriculum [deps req] (edit-content :curriculum deps req))
(defn update-curriculum [deps req] (update-content :curriculum deps req))
(defn publish-curriculum [deps req] (publish-content :curriculum deps req))
(defn unpublish-curriculum [deps req] (unpublish-content :curriculum deps req))
(defn delete-curriculum [deps req] (delete-content :curriculum deps req))
