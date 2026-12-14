(ns galt.comments.adapters.comment-handlers
  (:require
   [clojure.string :as str]
   [galt.comments.adapters.presentation :as presentation]
   [galt.comments.domain.comment-repository :as cr]
   [galt.comments.domain.entities.comment :refer [nest-comments]]
   [galt.core.adapters.number-helpers :refer [->int]]
   [galt.core.adapters.presentation-helpers :as presentation-helpers]
   [galt.core.adapters.sse-helpers :refer [with-sse]]
   [galt.core.adapters.time-helpers :as th]
   [galt.core.adapters.url-helpers :as url-helpers]
   [galt.core.views.datastar-helpers :refer [d*-backend-action]]
   [galt.shared.translation :as translation]
   [galt.users.domain.user-repository :as ur]
   [ring.util.http-status :as http-status]))

(defn- entity-route-name
  [entity-type]
  (case entity-type
    :events :events/by-id
    :posts :posts/by-id))

(defn send-comment
  [{:keys [comment-repo link-for-route]} req]
  (let [entity-type (keyword (get-in req [:path-params :entity-type]))
        entity-id (parse-uuid (get-in req [:path-params :entity-id]))
        parent-id (some-> (get-in req [:params :parent-id]) not-empty parse-long)
        content (some-> (get-in req [:params :content]) str/trim)
        author-id (get-in req [:session :user-id])
        fallback-url (when (and entity-id link-for-route)
                       (link-for-route (entity-route-name entity-type) {:id entity-id}))
        return-to-url (or (url-helpers/safe-return-to (get-in req [:params :return-to]))
                          fallback-url
                          "/")]
    (when (and entity-id author-id (not (str/blank? content)))
      (cr/add-comment comment-repo entity-id entity-type {:parent-id parent-id
                                                          :content content
                                                          :author-id author-id}))
    {:status http-status/see-other :headers {"Location" return-to-url}}))

(defn add-datastar-action
  [base-route comment]
  (assoc comment
         :datastar-modal-action
         (d*-backend-action base-route :get {:action "open-modal" :parent-id (:id comment)})))

(defn- enrich-comment
  [asset-url comment-base-url translator locale default-author-name comment]
  (-> comment
      (assoc :created-at (th/short-format-with-time (:created-at comment) translator locale)
             :author-name (if (str/blank? (:author-name comment))
                            default-author-name
                            (:author-name comment))
             :author-avatar (presentation-helpers/user-avatar-url
                             asset-url (:author-avatar comment)))
      (->> (add-datastar-action comment-base-url))))

(defn show-comments
  [{:keys [comment-repo user-repo asset-url link-for-route translator]} req]
  (let [locale (:locale req)
        t (translation/translator-fn translator locale)
        default-author-name (t :comments/default-author)
        entity-type (keyword (get-in req [:path-params :entity-type]))
        entity-id (parse-uuid (get-in req [:path-params :entity-id]))
        action (keyword (get-in req [:params :action]))
        entity-url (link-for-route (entity-route-name entity-type) {:id entity-id})
        parent-id (->int (get-in req [:params :parent-id]))
        user-id (get-in req [:session :user-id])
        signed-in? (some? user-id)
        current-user (when (and user-id user-repo)
                       (ur/find-user-by-id user-repo user-id))
        query-params (if (= action :open-modal)
                       {:comment-id parent-id}
                       {:limit 200})
        comments (cr/list-comments comment-repo entity-id entity-type query-params)
        comment-base-url (link-for-route :comments {:entity-id entity-id :entity-type (name entity-type)})
        rich-comments (->> comments
                           (map (partial enrich-comment asset-url comment-base-url translator locale default-author-name))
                           nest-comments)
        model {:add-comment-action comment-base-url
               :return-to entity-url
               :login-url (url-helpers/add-query-params "/login" {:return_to entity-url})
               :signed-in? signed-in?
               :current-user-avatar (presentation-helpers/user-avatar-url
                                     asset-url (:avatar current-user))
               :current-user-name (or (not-empty (:name current-user)) default-author-name)
               :total-count (count comments)
               :parent-id nil
               :comments rich-comments
               :translator translator
               :locale locale}]
    (with-sse req
      (fn [send!]
        (if (= action :open-modal)
          (when (and signed-in? (seq rich-comments))
            (send! :html
                   (presentation/comment-form-modal (merge (first rich-comments)
                                                           {:parent-id parent-id
                                                            :add-comment-action comment-base-url
                                                            :return-to entity-url
                                                            :translator translator
                                                            :locale locale}))
                   {:selector "#comment-modal" :patch-mode "inner"})
            (send! :signals {:showCommentModal true}))
          (send! :html (presentation/present model) {:selector "#comments"}))))))
