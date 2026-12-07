(ns galt.core.adapters.view-models
  (:require
    [galt.users.domain.user-repository :refer [find-user-by-id]]
    [clojure.string :as str]))

(defn navbar-model
  [{:keys [user-repo asset-url]} req]
  (let [route-id (get-in req [:reitit.core/match :data :id])
        user-id (get-in req [:session :user-id])
        user (find-user-by-id user-repo user-id)
        avatar (asset-url (get user :avatar "/assets/images/profile-user-account.svg"))
        name (or (get user :name) "Login")
        logged-in? (not (nil? user))
        login-user {:name name
                    :avatar avatar
                    :placeholder? (nil? (:avatar user))
                    :href (if logged-in? "/users/me" "/members/login")}
        login-item {:id :login :title "Log in" :href "/members/login"}
        logout-item {:id :logout :title "Log out" :data-on:click "@post('/members/logout')"}
        session-item (if logged-in? logout-item login-item)]
     {:user login-user
      :admin? (boolean (get-in req [:session :admin]))
      :items [{:title "Connect" :href "/connect" :selected? (= :connect route-id)}
              {:title "Learn" :href "/learn" :selected? (= :learn route-id)}
              {:title "Users" :href "/users" :selected? (= :users route-id)}
              {:title "Groups" :href "/groups" :selected? (= :groups route-id)}
              {:title "Posts" :href "/posts" :selected? (= :posts route-id)}
              {:title "Events" :href "/events" :selected? (= :events route-id)}
              {:title "World map" :href "/world-map" :selected? (= :world-map route-id)}]
     :dropdown [{:id :profile :title "Profile" :href "/users/me" :selected? (= :profile route-id)}
                {:id :invitations :title "Invitations" :href "/invitations" :selected? (= :invitations route-id)}
                session-item]}))

(defn layout-model
  "Takes route dependencies, request object and content hiccup vector
  Returns a map suitable for rendering the page layout"
  [deps req]
  (let [title-source-from-route (or
                                  (get-in req [:reitit.core/match :data :id])
                                  (get-in req [:reitit.core/match :data :name]))
        page-title (str/capitalize (name title-source-from-route))]
    {:page-title page-title
     :path (get-in req [:reitit.core/match :path])
     :navbar (navbar-model deps req)
     :head-tags []
     :content [:div "Empty"]}))
