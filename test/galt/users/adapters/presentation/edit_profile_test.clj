(ns galt.users.adapters.presentation.edit-profile-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.core.adapters.presentation-helpers :as presentation-helpers]
   [galt.core.infrastructure.web.helpers :as web-helpers]
   [galt.users.adapters.presentation.edit-profile :as edit-profile]))

(def ^:private model
  {:action-url "/users/me"
   :profile-url "/users/me"
   :name "Spotless Source"
   :handle "SpotlessSource"
   :description "Sound money reader."
   :avatar presentation-helpers/default-user-avatar
   :avatar-value ""
   :admin? true
   :errors nil
   :countries [{:code "EE" :emoji "🇪🇪" :name "Estonia"
                :latitude 58.5953 :longitude 25.0136}]
   :location-values {:country-code "EE"
                     :city-id "42"
                     :location-name "Tartu"
                     :latitude "58.3776"
                     :longitude "26.7290"}})

(defn- render
  [data]
  (web-helpers/render-html (edit-profile/present data)))

(deftest the-profile-editor-renders-its-sections-and-copy
  (let [html (render model)]
    (testing "page head"
      (is (str/includes? html "Back to Profile"))
      (is (str/includes? html "Edit Profile"))
      (is (str/includes? html "Role: Admin")))
    (testing "the shared location picker with the ADR 0006 notice"
      (is (str/includes? html "Your location is shown with your name on the Connect map."))
      (is (str/includes? html "id=\"profile-edit-map\""))
      (is (str/includes? html "Clear location")))
    (testing "the form posts to the model's action URL"
      (is (str/includes? html "action=\"/users/me\"")))
    (testing "the actions replace the old first-login card"
      (is (str/includes? html "Save Profile"))
      (is (str/includes? html "Cancel"))
      (is (not (str/includes? html "Skip for now"))))
    (testing "the old Groups section is gone"
      (is (not (str/includes? html "name=\"group"))))))

(deftest invalid-fields-use-the-stitch-error-styling
  (let [html (render (assoc model
                            :name "ab"
                            :handle "TakenHandle"
                            :errors {:name ["Name must be 3 to 42 characters."]
                                     :handle ["This handle is already taken. Please choose another."]}))]
    (is (str/includes? html "border-status-error"))
    (is (str/includes? html "aria-invalid=\"true\""))
    (is (str/includes? html "role=\"alert\""))
    (is (str/includes? html "Name must be 3 to 42 characters."))
    (is (str/includes? html "This handle is already taken. Please choose another."))
    (is (str/includes? html "value=\"ab\""))
    (is (str/includes? html "value=\"TakenHandle\""))))

(deftest user-entered-text-is-escaped
  (let [html (render (assoc model
                            :name "<script>alert(1)</script>"
                            :handle "Ada<script>"
                            :description "<script>alert(2)</script>"))]
    (is (not (str/includes? html "<script>alert(1)</script>")))
    (is (not (str/includes? html "<script>alert(2)</script>")))
    (is (str/includes? html "&lt;script&gt;alert(1)&lt;/script&gt;"))
    (is (str/includes? html "&lt;script&gt;alert(2)&lt;/script&gt;")))
  (testing "the Description textarea keeps its escaping"
    (is (str/includes? (render (assoc model :description "<img src=x onerror=alert(1)>"))
                       "&lt;img src=x onerror=alert(1)&gt;"))))

(deftest a-form-level-error-is-an-alert
  (let [html (render (assoc model :errors {:user ["There was an error updating this user"]}))]
    (is (str/includes? html "role=\"alert\""))
    (is (str/includes? html "There was an error updating this user"))))

(deftest a-non-admin-sees-no-role-pill
  (is (not (str/includes? (render (assoc model :admin? false)) "Role: Admin"))))
