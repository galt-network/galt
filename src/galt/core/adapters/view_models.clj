(ns galt.core.adapters.view-models
  (:require
    [clojure.string :as str]
    [galt.core.adapters.presentation-helpers :as presentation-helpers]
    [galt.shared.translation :as translation]
    [galt.users.domain.user-repository :refer [find-user-by-id]]))

(defn navbar-model
  [{:keys [user-repo asset-url translator]} req]
  (let [locale (or (:locale req) translation/default-locale)
        t (partial translation/translate translator locale)
        route-id (get-in req [:reitit.core/match :data :id])
        user-id (get-in req [:session :user-id])
        user (find-user-by-id user-repo user-id)
        logged-in? (not (nil? user))
        avatar (if logged-in?
                 (presentation-helpers/user-avatar-url asset-url (:avatar user))
                 "/assets/images/profile-user-account.svg")
        name (or (get user :name) (t :nav/login))
        login-user {:name name
                    :avatar avatar
                    :placeholder? (not logged-in?)
                    :href (if logged-in? "/users/me/identities" "/login")}
        login-item {:id :login :title (t :nav/login) :href "/login"}
        logout-item {:id :logout :title (t :nav/logout) :data-on:click "@post('/logout')"}
        session-item (if logged-in? logout-item login-item)]
     {:user login-user
      :signed-in? logged-in?
      :admin? (boolean (:admin user))
      :items [{:title (t :nav/connect) :href "/connect" :selected? (= :connect route-id)}
              {:title (t :nav/learn) :href "/learn" :selected? (= :learn route-id)}]
     :dropdown [{:id :profile :title (t :nav/profile) :href "/users/me" :selected? (= :profile route-id)}
                {:id :invitations :title (t :nav/invitations) :href "/invitations" :selected? (= :invitations route-id)}
                session-item]}))

(defn layout-model
  "Takes route dependencies, request object and content hiccup vector
  Returns a map suitable for rendering the page layout"
  [{:keys [translator] :as deps} req]
  (let [locale (or (:locale req) translation/default-locale)
        title-source-from-route (or
                                  (get-in req [:reitit.core/match :data :id])
                                  (get-in req [:reitit.core/match :data :name]))
        page-title (str/capitalize (name title-source-from-route))]
    {:page-title page-title
     :locale locale
     :translator translator
     :path (get-in req [:reitit.core/match :path])
     :navbar (navbar-model deps req)
     :head-tags []
     :content [:div "Empty"]}))
