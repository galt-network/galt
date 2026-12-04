(ns galt.learn.adapters.handlers
  (:require [galt.learn.adapters.curriculum :as data]
            [galt.learn.adapters.presentation.admin.lesson-form :as lesson-form]
            [galt.learn.adapters.presentation.admin.studio :as admin-studio]
            [galt.learn.adapters.presentation.learn :as learn]
            [galt.learn.adapters.presentation.lesson :as lesson]
            [galt.learn.domain.lesson-repository :as repo]
            [galt.learn.domain.use-cases.lesson-form :as lesson-command]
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

(defn show-admin-studio
  [{:keys [render layout lesson-repo]} req]
  (let [lesson-count (or (repo/count-lessons lesson-repo) 0)
        pages (max 1 (long (Math/ceil (/ lesson-count lessons-per-page))))
        page (valid-page (get-in req [:params :page]) pages)
        lessons (repo/list-lessons lesson-repo {:limit lessons-per-page
                                                :offset (* (dec page) lessons-per-page)})]
    {:status http-status/ok
     :body (-> (admin-studio/present {:lessons lessons :page page :pages pages
                                      :lesson-count lesson-count})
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

(defn new-lesson
  [{:keys [galt-url] :as deps} _req]
  (assoc (lesson-form-page deps {:lesson (empty-lesson) :errors []
                                 :root-url galt-url :mode :new})
         :status http-status/ok))

(defn create-lesson
  [{:keys [lesson-repo gen-uuid galt-url] :as deps} req]
  (let [params (:params req)
        [status lesson errors] (lesson-command/create-lesson
                                 {:lesson-repo lesson-repo :gen-uuid gen-uuid}
                                 params)]
    (if (= :ok status)
      {:status http-status/see-other :headers {"Location" (str (lesson-url lesson) "?saved=1")}}
      (assoc (lesson-form-page deps {:lesson (lesson-command/parse-form params)
                                     :errors errors
                                     :root-url galt-url
                                     :mode :new})
             :status http-status/unprocessable-entity))))

(defn edit-lesson
  [{:keys [lesson-repo galt-url] :as deps} req]
  (if-let [lesson (repo/find-lesson-by-id lesson-repo (parse-uuid (get-in req [:path-params :id])))]
    (assoc (lesson-form-page deps {:lesson lesson :errors []
                                   :root-url galt-url :mode :edit
                                   :saved? (= "1" (get-in req [:params :saved]))})
           :status http-status/ok)
    {:status http-status/not-found :body "Lesson not found"}))

(defn update-lesson
  [{:keys [lesson-repo galt-url] :as deps} req]
  (let [id (parse-uuid (get-in req [:path-params :id]))
        params (:params req)
        [status _ errors] (lesson-command/update-lesson {:lesson-repo lesson-repo} id params)]
    (if (= :ok status)
      {:status http-status/see-other :headers {"Location" (str (lesson-url {:id id}) "?saved=1")}}
      (assoc (lesson-form-page deps {:lesson (assoc (lesson-command/parse-form params) :id id)
                                     :errors errors
                                     :root-url galt-url
                                     :mode :edit})
             :status http-status/unprocessable-entity))))
