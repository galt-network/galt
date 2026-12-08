(ns galt.posts.external.routes
  (:require
    [reitit.ring :as rr]
    [galt.posts.adapters.handlers :as handlers]))

(defn router
  [deps]
  (let [with-layout (:with-layout deps)
        with-deps-layout (partial with-layout deps)]
    (rr/router
      [["/posts" {:id :posts
                  :name :posts
                  :post {:handler (with-deps-layout handlers/create-post)
                          :min-role :user}
                   :get (with-deps-layout handlers/list-posts)}]
       ["/posts/new" {:id :posts
                      :name :posts/new
                      :conflicting true
                       :min-role :user
                       :get (with-deps-layout handlers/new-post)}]
       ["/posts/:id"
        ["" {:id :posts
             :conflicting true
             :name :posts/by-id
             :get (with-deps-layout handlers/show-post)}]
        ["/edit" {:id :posts
                  :name :posts.by-id/edit
                  :get {:handler (with-deps-layout handlers/edit-post)
                        :min-role :user}
                  :put {:handler (with-deps-layout handlers/update-post)
                         :min-role :user}}]]])))
