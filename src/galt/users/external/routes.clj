(ns galt.users.external.routes
  (:require
   [galt.core.infrastructure.bitcoin.lnurl :as lnurl]
   [galt.core.infrastructure.web.helpers :refer [->json]]
   [galt.users.adapters.handlers :as users]
   [galt.users.adapters.login-handlers :as login-handlers]
   [reitit.ring :as rr]))

(defn router
  [deps]
  (let [with-layout (:with-layout deps)
        with-deps-layout (partial with-layout deps)]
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
                     :get (with-deps-layout users/show-my-profile)
                     :put (with-deps-layout users/update-my-profile)
                     :min-role :user}]
       ["/users/me/edit" {:id :users
                          :name :users.me/edit
                          :min-role :user
                          :get (with-deps-layout users/edit-my-profile)}]
       ["/members/login" {:id :login
                          :name :members/login
                          :conflicting true
                          :get (with-deps-layout login-handlers/show-login)}]
       ["/members/logout" {:id :login
                           :conflicting true
                           :post (with-deps-layout login-handlers/logout)}]
       ["/members/login/lnurl-auth" {:id :lnurl-auth
                                     :name :members.login/lnurl-auth
                                     :get (with-layout
                                            (-> deps (assoc ,,, :->json ->json))
                                            login-handlers/lnurl-auth-callback)}]
       ["/users/:id" {:id :users
                      :name :users/by-id
                      :conflicting true
                      :get (with-deps-layout users/show-profile)}]])))
