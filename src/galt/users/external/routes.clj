(ns galt.users.external.routes
  (:require
   [galt.users.adapters.handlers :as users]
   [reitit.ring :as rr]))

(defn router
  [deps]
  (let [with-layout (:with-layout deps)
        with-deps-layout (partial with-layout deps)
        with-deps-new-layout (partial (:with-new-layout deps) deps)]
    (rr/router
      [["/users" {:id :users
                  :name :users
                  :get (with-deps-layout users/show-users-list)}]
       ["/users/search" {:id :users
                         :name :users/search
                         :conflicting true
                         :get (with-deps-layout users/search-users)}]
       ["/users/me" {:id :users
                     :name :users/me
                     :conflicting true
                     :get (with-deps-new-layout users/show-my-profile)
                     :put (with-deps-new-layout users/update-my-profile)
                     :min-role :user}]
       ["/users/me/edit" {:id :users
                          :name :users.me/edit
                          :min-role :user
                          :get (with-deps-new-layout users/edit-my-profile)}]
       ["/users/me/handle-check" {:id :users
                                  :name :users.me/handle-check
                                  :min-role :user
                                  :get (partial users/check-handle deps)}]
       ["/users/me/welcome" {:id :users
                             :name :users.me/welcome
                             :min-role :user
                             :get (with-deps-new-layout users/show-profile-completion)
                             :put (with-deps-new-layout users/update-profile-completion)}]
       ["/users/me/connections" {:id :users
                                 :name :users.connections/me-directory
                                 :conflicting true
                                 :min-role :user
                                 :get (partial users/show-profile-connections deps)}]
       ["/users/:id/connections" {:id :users
                                  :name :users.connections/directory
                                  :conflicting true
                                  :get (partial users/show-profile-connections deps)}]
       ["/users/:id" {:id :users
                      :name :users/by-id
                      :conflicting true
                      :get (with-deps-new-layout users/show-profile)}]])))
