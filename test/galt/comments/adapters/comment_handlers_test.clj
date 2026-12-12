(ns galt.comments.adapters.comment-handlers-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is]]
   [galt.comments.adapters.comment-handlers :as handlers]
   [galt.comments.domain.comment-repository :as cr]
   [galt.core.adapters.presentation-helpers :as presentation-helpers]
   [galt.core.adapters.sse-helpers :as sse]
   [galt.core.infrastructure.web.helpers :as web-helpers]
   [galt.users.domain.user-repository :as ur]
   [java-time.api :as jt]
   [ring.mock.request :as mock]))

(def ^:private entity-id
  #uuid "01900000-0000-7000-8000-000000000010")

(def ^:private user-id
  #uuid "01900000-0000-7000-8000-000000000011")

(defn- comment-repo
  [comments]
  (reify cr/CommentRepository
    (add-comment [_ _ _ _] nil)
    (get-comment [_ _] nil)
    (delete-comment [_ _] nil)
    (list-comments [_ _ _ _] comments)))

(defn- user-repo
  [user]
  (reify ur/UserRepository
    (find-user-by-id [_ id] (when (= id (:id user)) user))))

(defn- capture-sse
  [_req send-cb]
  (let [sent (atom [])]
    (send-cb (fn [& args] (swap! sent conj (vec args))))
    {:status 200 :body @sent}))

(defn- link-for-route
  [route params]
  (case route
    :events/by-id (str "/events/" (:id params))
    :comments (str "/events/" (:entity-id params) "/comments")))

(defn- comments-html
  [comments user]
  (let [deps {:comment-repo (comment-repo comments)
              :user-repo (user-repo user)
              :asset-url (fn [key] (when (seq key) (str "/files/" key)))
              :link-for-route link-for-route}
        req (assoc (mock/request :get (str "/events/" entity-id "/comments"))
                   :path-params {:entity-type "events" :entity-id (str entity-id)}
                   :session {:user-id (:id user)})]
    (with-redefs [sse/with-sse capture-sse]
      (let [response (handlers/show-comments deps req)]
        (->> (:body response)
             (filter #(= :html (first %)))
             first
             second
             web-helpers/render-html)))))

(def ^:private sample-comment
  {:id 1
   :author-name "Ada"
   :content "A considered note."
   :created-at (jt/local-date-time 2026 12 10 14 30)
   :parent-id nil})

(deftest comments-without-avatars-use-the-default-user-avatar
  (let [html (comments-html [sample-comment] {:id user-id :name "Me"})
        src (str "src=\"" presentation-helpers/default-user-avatar "\"")]
    (is (= 2 (count (re-seq (re-pattern src) html)))
        "both the comment author and the signed-in commenter fall back")))

(deftest comments-keep-custom-avatar-urls
  (let [html (comments-html [(assoc sample-comment :author-avatar "public/ada.png")]
                            {:id user-id :name "Me" :avatar "public/me.png"})]
    (is (str/includes? html "src=\"/files/public/ada.png\""))
    (is (str/includes? html "src=\"/files/public/me.png\""))
    (is (not (str/includes? html presentation-helpers/default-user-avatar)))))
