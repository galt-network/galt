(ns galt.learn.adapters.handlers
  (:require [clojure.string :as str]
            [galt.core.infrastructure.web.helpers :as web]
            [galt.learn.adapters.curriculum :as data]
            [galt.learn.adapters.presentation.admin.lesson-form :as lesson-form]
            [galt.learn.adapters.presentation.admin.preview :as preview]
            [galt.learn.adapters.presentation.admin.studio :as admin-studio]
            [galt.learn.adapters.presentation.learn :as learn]
            [galt.learn.adapters.presentation.lesson :as lesson]
            [galt.learn.domain.lesson-repository :as repo]
            [galt.learn.domain.use-cases.lesson-form :as lesson-command]
            [galt.learn.domain.use-cases.publish :as publish]
            [ring.util.http-status :as http-status]))

(defn show-learn
  [{:keys [render layout curriculum]} _req]
  {:status http-status/ok
   :body (-> (curriculum) learn/present layout render)})

(defn show-lesson
  [{:keys [render layout curriculum]} req]
  (let [{:keys [module-slug lesson-slug]} (:path-params req)]
    (if-let [found (data/find-lesson (curriculum) module-slug lesson-slug)]
      {:status http-status/ok
       :body (-> found lesson/present layout render)}
      {:status http-status/not-found
       :body (-> (lesson/not-found) layout render)})))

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
  [{:keys [render layout lesson-repo]} req]
  (let [lesson-count (or (repo/count-lessons lesson-repo) 0)
        pages (max 1 (long (Math/ceil (/ lesson-count lessons-per-page))))
        page (valid-page (get-in req [:params :page]) pages)
        lessons (repo/list-lessons lesson-repo {:limit lessons-per-page
                                                :offset (* (dec page) lessons-per-page)})]
    {:status http-status/ok
     :body (-> (admin-studio/present {:lessons (with-state lessons)
                                      :page page :pages pages
                                      :lesson-count lesson-count
                                      :notice (notice (:params req))})
               layout render)}))

(defn- empty-lesson
  []
  {:title "" :slug "" :summary "" :topics [] :content "" :reward-obj 0})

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
  [{:keys [lesson-repo]} params id]
  (if (nil? (:publish-timing params))
    [:ok nil]
    (let [[status value] (publish/parse-timing params (java.time.LocalDateTime/now))
          existing (some->> id (repo/find-lesson-by-id lesson-repo) :publish-at)]
      (cond
        (= :error status) [:error value]
        (and (= "immediate" (:publish-timing params))
             existing
             (.isBefore ^java.time.LocalDateTime existing (java.time.LocalDateTime/now)))
        [:ok existing]
        :else [:ok value]))))

(defn- form-lesson
  [{:keys [asset-url]} lesson]
  (assoc lesson
         :thumbnail-url (when (:thumbnail-key lesson) (asset-url (:thumbnail-key lesson)))
         :video-url (or (:video-url lesson)
                        (when (:video-key lesson) (asset-url (:video-key lesson))))))

(defn new-lesson
  [{:keys [galt-url] :as deps} _req]
  (assoc (lesson-form-page deps {:lesson (empty-lesson) :errors []
                                 :root-url galt-url :mode :new})
         :status http-status/ok))

(defn create-lesson
  [{:keys [lesson-repo gen-uuid galt-url] :as deps} req]
  (let [params (merge (:params req) (media-command deps (:params req)))
        [status publish-at] (publish-at-for deps params nil)]
    (if (= :error status)
      (assoc (lesson-form-page deps {:lesson (lesson-command/parse-form params)
                                     :errors [publish-at]
                                     :root-url galt-url
                                     :mode :new})
             :status http-status/unprocessable-entity)
      (let [[status lesson errors] (lesson-command/create-lesson
                                     {:lesson-repo lesson-repo :gen-uuid gen-uuid}
                                     params
                                     publish-at)]
        (if (= :ok status)
          {:status http-status/see-other :headers {"Location" (str (lesson-url lesson) "?saved=1")}}
          (assoc (lesson-form-page deps {:lesson (lesson-command/parse-form params)
                                         :errors errors
                                         :root-url galt-url
                                         :mode :new})
                 :status http-status/unprocessable-entity))))))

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
        [status publish-at] (publish-at-for deps params id)]
    (if (= :error status)
      (assoc (lesson-form-page deps {:lesson (assoc (lesson-command/parse-form params) :id id)
                                     :errors [publish-at]
                                     :root-url galt-url
                                     :mode :edit})
             :status http-status/unprocessable-entity)
      (let [[status _ errors] (lesson-command/update-lesson {:lesson-repo lesson-repo} (assoc params :id id) publish-at)]
        (if (= :ok status)
          {:status http-status/see-other :headers {"Location" (str (lesson-url {:id id}) "?saved=1")}}
          (assoc (lesson-form-page deps {:lesson (assoc (lesson-command/parse-form params) :id id)
                                         :errors errors
                                         :root-url galt-url
                                         :mode :edit})
                 :status http-status/unprocessable-entity))))))

(defn- slug-status
  [lesson-repo slug]
  (when-let [other (repo/find-lesson-by-slug lesson-repo slug)]
    (str "Already used by " (:title other) ".")))

(defn slug-check
  [{:keys [lesson-repo]} req]
  (let [{:keys [title slug slugEdited]} (web/get-signals req)
        slug (cond
               (and (not slugEdited) (seq (str title))) (lesson-command/slug-from-title title)
               (seq (str slug)) (str/trim slug)
               :else "")]
    {:status http-status/ok
     :headers {"Content-Type" "application/json"}
     :body (web/->json {:slug slug
                        :slugStatus (or (slug-status lesson-repo slug) "")})}))

(defn topics-preview
  [{:keys [render]} req]
  (let [topics (lesson-command/normalize-topics (:topics (web/get-signals req)))]
    {:status http-status/ok
     :headers {"Content-Type" "text/html"
               "datastar-selector" "#topics-preview"
               "datastar-mode" "inner"}
     :body (render (into [:<>] (map admin-studio/topic-pill topics)))}))

(defn publish-lesson
  [{:keys [lesson-repo]} req]
  (let [[status publish-at] (publish/parse-timing (:params req) (java.time.LocalDateTime/now))]
    (if (= :ok status)
      (do
        (repo/update-lesson lesson-repo (parse-uuid (get-in req [:path-params :id]))
                            {:publish-at publish-at})
        {:status http-status/see-other :headers {"Location" "/learn/admin?saved=1"}})
      {:status http-status/see-other
       :headers {"Location" (str "/learn/admin?error="
                                 (java.net.URLEncoder/encode publish-at "UTF-8"))}})))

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
                                 :state (publish/state lesson (java.time.LocalDateTime/now))})
               layout render)}
    {:status http-status/not-found :body "Lesson not found"}))
