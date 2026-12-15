(ns galt.users.adapters.presentation.profile-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.users.adapters.presentation.profile :as profile]
   [hiccup2.core :as h]))

(def alice #uuid "01900000-0000-7000-8000-000000000101")
(def bob #uuid "01900000-0000-7000-8000-000000000102")

(defn- html
  [hiccup]
  (str (h/html hiccup)))

(defn- model
  [overrides]
  (merge {:user {:id alice
                 :name "Ada Lovelace"
                 :handle "AdaLovelace"
                 :handle-label "@AdaLovelace"
                 :avatar-url "/assets/images/default-user-avatar.png"
                 :admin? false}
          :location-label "London • GB"
          :is-owner? false
          :edit-href "/users/me/edit"
          :banner nil
          :description nil
          :connections {:active-tab :people
                        :show-common? false
                        :common-only? false
                        :directory-url (str "/users/" alice "/connections")
                        :people {:total 0
                                 :people []
                                 :empty? true
                                 :exhausted? true
                                 :next-offset 0
                                 :summary "0 connections"
                                 :people-url (str "/users/" alice "/connections")
                                 :show-common? false}
                        :groups {:total 0
                                 :groups []
                                 :empty? true
                                 :exhausted? true
                                 :next-offset 0
                                 :summary "0 connections"
                                 :groups-url (str "/users/" alice "/connections")}}}
         overrides))

(deftest the-identity-banner-shows-the-profile-details
  (let [markup (html (profile/present (model nil)))]
    (is (str/includes? markup "<h1"))
    (is (str/includes? markup "Ada Lovelace"))
    (is (str/includes? markup "@AdaLovelace"))
    (is (str/includes? markup "London • GB"))
    (is (str/includes? markup "location_on"))
    (is (str/includes? markup "/assets/images/default-user-avatar.png"))
    (is (not (str/includes? markup ">Admin<")))))

(deftest admins-get-the-admin-pill
  (let [markup (html (profile/present
                      (model {:user (assoc (:user (model nil))
                                           :admin? true)})))]
    (is (str/includes? markup ">Admin<"))
    (is (str/includes? markup "bg-primary-container"))))

(deftest optional-banner-fields-are-omitted
  (let [markup (html (profile/present
                      (model {:user (assoc (:user (model nil))
                                           :handle nil
                                           :handle-label nil)
                              :location-label nil})))]
    (is (not (str/includes? markup "location_on")))
    (is (not (str/includes? markup ">@")))))

(deftest the-owner-sees-edit-profile-and-other-viewers-do-not
  (testing "own profile"
    (let [markup (html (profile/present (model {:is-owner? true})))]
      (is (str/includes? markup "Edit Profile"))
      (is (str/includes? markup "href=\"/users/me/edit\""))
      (is (str/includes? markup ">edit<"))))
  (testing "another profile"
    (let [markup (html (profile/present
                        (model {:is-owner? false
                                :banner {:state :none
                                         :connect-url "/users/x/connect"
                                         :accept-url "/users/x/connection/accept"}})))]
      (is (not (str/includes? markup "Edit Profile")))
      (is (str/includes? markup "Connect"))
      (is (str/includes? markup "id=\"connect-modal\""))
      (is (str/includes? markup "Connect with Ada Lovelace"))))
  (testing "an anonymous visitor gets no action"
    (let [markup (html (profile/present
                        (model {:banner {:state :anonymous}})))]
      (is (not (str/includes? markup "Edit Profile")))
      (is (not (str/includes? markup "profile-connection-action")))
      (is (not (str/includes? markup "id=\"connect-modal\""))))))

(deftest about-renders-markdown-and-is-omitted-when-blank
  (let [markup (html (profile/present
                      (model {:description "**Sound** money\n\n> Sovereignty"})))]
    (is (str/includes? markup ">About<"))
    (is (str/includes? markup "<strong>Sound</strong>"))
    (is (str/includes? markup "<blockquote")))
  (let [markup (html (profile/present
                      (model {:description "<script>alert(1)</script>"})))]
    (is (not (str/includes? markup "<script>alert(1)</script>")))
    (is (str/includes? markup "&lt;script&gt;alert(1)&lt;/script&gt;")))
  (doseq [blank [nil "" "   "]]
    (let [markup (html (profile/present (model {:description blank})))]
      (is (not (str/includes? markup ">About<")))
      (is (not (str/includes? markup "profile-about"))))))

(deftest user-entered-banner-text-is-escaped
  (let [markup (html (profile/present
                      (model {:user {:id alice
                                     :name "<script>alert(1)</script>"
                                     :handle "<b>handle</b>"
                                     :handle-label "@<b>handle</b>"
                                     :avatar-url "/a.png"
                                     :admin? false}
                              :location-label "<i>London</i>"})))]
    (is (not (str/includes? markup "<script>alert(1)</script>")))
    (is (str/includes? markup "&lt;script&gt;alert(1)&lt;/script&gt;"))
    (is (str/includes? markup "&lt;b&gt;handle&lt;/b&gt;"))
    (is (str/includes? markup "&lt;i&gt;London&lt;/i&gt;"))))

(deftest error-pages-are-tailwind
  (let [markup (html (profile/present-error 404 "Profile not found"))]
    (is (str/includes? markup "Profile not found"))
    (is (str/includes? markup "rounded-xl"))
    (is (str/includes? markup "href=\"/\"")))
  (let [markup (html (profile/present-error 400 "Invalid profile address"))]
    (is (str/includes? markup "Invalid profile address"))
    (is (str/includes? markup "rounded-xl"))))
