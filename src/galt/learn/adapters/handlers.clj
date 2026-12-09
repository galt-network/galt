(ns galt.learn.adapters.handlers
  (:require [clojure.string :as str]
            [galt.core.adapters.sse-helpers :refer [with-sse]]
            [galt.core.infrastructure.web.helpers :as web]
            [galt.learn.adapters.presentation.admin.content-form :as content-form]
            [galt.learn.adapters.presentation.admin.lesson-form :as lesson-form]
            [galt.learn.adapters.presentation.admin.preview :as preview]
            [galt.learn.adapters.presentation.admin.studio :as admin-studio]
            [galt.learn.adapters.presentation.learn :as learn]
            [galt.learn.adapters.presentation.lesson :as lesson]
            [galt.learn.domain.curriculum-repository :as cr]
            [galt.learn.domain.lesson-repository :as repo]
            [galt.learn.domain.module-repository :as mr]
            [galt.learn.domain.topic-repository :as topic-repo]
            [galt.learn.domain.topics :as topics]
            [galt.learn.domain.use-cases.catalog :as catalog]
            [galt.learn.domain.use-cases.content-form :as content-command]
            [galt.learn.domain.use-cases.dismiss-topic-suggestion :as dismiss-suggestion]
            [galt.learn.domain.use-cases.lesson-form :as lesson-command]
            [galt.learn.domain.use-cases.list-topic-suggestions :as list-suggestions]
            [galt.learn.domain.use-cases.publish :as publish]
            [galt.learn.domain.use-cases.save-topic-suggestion :as save-topic-suggestion]
            [ring.util.http-status :as http-status]))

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

(defn show-learn
  [{:keys [render layout] :as deps} req]
  {:status http-status/ok
   :body (-> (published-content deps)
             (catalog/catalog {:view (get-in req [:query-params "view"])
                               :topic (get-in req [:query-params "topic"])})
             learn/present
             layout
             render)})

(defn show-lesson
  [{:keys [render layout lesson-repo] :as deps} req]
  (let [lesson (repo/find-lesson-by-slug lesson-repo (get-in req [:path-params :lesson-slug]))]
    (if (and lesson (= :published (publish/state lesson (java.time.LocalDateTime/now))))
      {:status http-status/ok
       :body (let [page (-> (form-lesson deps lesson)
                            (merge (catalog/lesson-context lesson (:modules (published-content deps))))
                            (assoc :read-minutes (preview/read-minutes (:content lesson))))]
               (-> page lesson/present layout render))}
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
  [{:keys [render layout lesson-repo module-repo curriculum-repo topic-suggestion-repo]} req]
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
                                   {:topic-suggestion-repo topic-suggestion-repo}))]
    {:status http-status/ok
     :body (-> (admin-studio/present
                 {:lessons (map #(assoc % :found-in (get found-in (:id %))) (with-state lessons))
                  :page page :pages pages :lesson-count lesson-count
                  :modules (with-state (mr/list-modules module-repo {}))
                  :module-count (or (mr/count-modules module-repo) 0)
                  :curricula (with-state (cr/list-curricula curriculum-repo
                                                            {:limit lessons-per-page
                                                             :offset (* (dec curricula-page) lessons-per-page)}))
                  :curricula-page curricula-page :curricula-pages curricula-pages
                  :curriculum-count curriculum-count
                  :topic-suggestions topic-suggestions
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
  [existing params]
  (publish/publish-at-for params existing (java.time.LocalDateTime/now)))

(defn- lesson-publish-at
  [{:keys [lesson-repo]} params id]
  (publish-at-for (:publish-at (when id (repo/find-lesson-by-id lesson-repo id))) params))

(defn new-lesson
  [{:keys [galt-url] :as deps} _req]
  (assoc (lesson-form-page deps {:lesson (empty-lesson) :errors []
                                 :root-url galt-url :mode :new})
         :status http-status/ok))

(defn create-lesson
  [{:keys [lesson-repo gen-uuid galt-url] :as deps} req]
  (let [params (merge (:params req) (media-command deps (:params req)))
        [status publish-at errors] (lesson-publish-at deps params nil)]
    (if (= :error status)
      (assoc (lesson-form-page deps {:lesson (lesson-command/parse-form params)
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
        [status publish-at errors] (lesson-publish-at deps params id)]
    (if (= :error status)
      (assoc (lesson-form-page deps {:lesson (assoc (lesson-command/parse-form params) :id id)
                                     :errors errors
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
  (when-let [title (repo/find-lesson-title-by-slug lesson-repo slug)]
    (str "Already used by " title ".")))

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
                                 :state (publish/state lesson (java.time.LocalDateTime/now))})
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
        item (if (seq (:topics item))
               item
               (assoc item :topics (content-command/top-topics (child-find deps (get item child-ids)))))
        item (assoc item :thumbnail-url (when (:thumbnail-key item) ((:asset-url deps) (:thumbnail-key item))))]
    (assoc opts
           :kind kind
           :item item
           :errors errors
           :selected (let [ids (get item child-ids)]
                       (vec (cond (nil? ids) [] (coll? ids) ids :else [ids])))
           :items (list deps))))

(defn- content-page
  [{:keys [layout render]} model]
  {:body (-> (content-form/present model) layout render)})

(defn- create-content-form
  [kind deps _req]
  (assoc (content-page deps (form-model kind deps {:title "" :summary "" :topics [] :content ""} [] {:mode :new}))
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

(defn- create-content
  [kind deps req]
  (let [{:keys [create path]} (content-kinds kind)
        params (:params req)
        [timing publish-at publish-errors] (publish-at-for nil params)
        [status item errors] (if (= :ok timing)
                               (create deps (merge params (media-command deps params)) publish-at)
                               [:error nil publish-errors])]
    (if (= :ok status)
      {:status http-status/see-other
       :headers {"Location" (str path "/" (:id item) "/edit?saved=1")}}
      (assoc (content-page deps (form-model kind deps (merge (content-command/parse-form params) (select-keys params [:lesson-ids :module-ids])) errors {:mode :new}))
             :status http-status/unprocessable-entity))))

(defn- update-content
  [kind deps req]
  (let [{:keys [noun update path]} (content-kinds kind)
        id (parse-uuid (get-in req [:path-params :id]))
        existing (find-content kind deps id)
        params (:params req)]
    (cond
      (nil? existing)
      {:status http-status/not-found :body (str noun " not found")}

      :else
      (let [[timing publish-at publish-errors] (publish-at-for (:publish-at existing) params)
            [status _item errors] (if (= :ok timing)
                                   (update deps id (merge params (media-command deps params)) publish-at)
                                   [:error nil publish-errors])]
        (if (= :ok status)
          {:status http-status/see-other :headers {"Location" (str path "/" id "/edit?saved=1")}}
          (assoc (content-page deps (form-model kind deps (assoc (merge (content-command/parse-form params) (select-keys params [:lesson-ids :module-ids])) :id id) errors {:mode :edit}))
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

(defn new-module [deps req] (create-content-form :module deps req))
(defn create-module [deps req] (create-content :module deps req))
(defn edit-module [deps req] (edit-content :module deps req))
(defn update-module [deps req] (update-content :module deps req))
(defn publish-module [deps req] (publish-content :module deps req))
(defn unpublish-module [deps req] (unpublish-content :module deps req))
(defn delete-module [deps req] (delete-content :module deps req))

(defn new-curriculum [deps req] (create-content-form :curriculum deps req))
(defn create-curriculum [deps req] (create-content :curriculum deps req))
(defn edit-curriculum [deps req] (edit-content :curriculum deps req))
(defn update-curriculum [deps req] (update-content :curriculum deps req))
(defn publish-curriculum [deps req] (publish-content :curriculum deps req))
(defn unpublish-curriculum [deps req] (unpublish-content :curriculum deps req))
(defn delete-curriculum [deps req] (delete-content :curriculum deps req))
