(ns galt.users.adapters.presentation.profile-completion-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.users.adapters.presentation.profile-completion :as completion]
   [hiccup2.core :as h]))

(defn- html
  [model]
  (str (h/html (completion/present model))))

(def ^:private model
  {:name "Spotless Source"
   :avatar "/assets/images/default-user-avatar.png"
   :avatar-value nil
   :description "Exploring Austrian economics."
   :return-to "/groups?x=1"
   :skip-url "/groups?x=1"
   :action "/users/me/welcome"})

(deftest the-profile-completion-form-has-only-the-three-fields
  (let [body (html model)]
    (testing "the generated name and bio are pre-filled"
      (is (str/includes? body "value=\"Spotless Source\""))
      (is (str/includes? body "Exploring Austrian economics.")))
    (testing "the avatar preview defaults to the standard User avatar"
      (is (str/includes? body "src=\"/assets/images/default-user-avatar.png\""))
      (is (str/includes? body "Upload Avatar"))
      (is (str/includes? body "Square JPG or PNG, optional")))
    (testing "there is no Handle or Location field"
      (is (not (str/includes? body "user-handle")))
      (is (not (str/includes? body "user-location")))
      (is (not (str/includes? body "name=\"location-name\""))))
    (testing "the form submits as a PUT to the completion route"
      (is (str/includes? body "action=\"/users/me/welcome\""))
      (is (str/includes? body "name=\"_method\""))
      (is (str/includes? body "value=\"PUT\"")))
    (testing "the actions and footer match the design"
      (is (str/includes? body "Save &amp; Continue"))
      (is (str/includes? body "Skip for now"))
      (is (str/includes? body "href=\"/groups?x=1\""))
      (is (str/includes? body "You can change this later in settings")))
    (testing "the Display Name validates live through Datastar"
      (is (str/includes? body "data-bind=\"displayName\""))
      (is (str/includes? body "data-on:input"))
      (is (str/includes? body "data-class:border-status-error")))))

(deftest an-invalid-name-renders-the-stitch-error-state
  (let [body (html (assoc model
                          :errors {:name ["Name must be 3 to 42 characters."]}))]
    (is (str/includes? body "border-status-error"))
    (is (str/includes? body "aria-invalid=\"true\""))
    (is (str/includes? body "role=\"alert\""))
    (is (str/includes? body "Name must be 3 to 42 characters."))
    (is (str/includes? body ">error<"))))

(deftest entered-text-is-escaped
  (let [body (html (assoc model
                          :name "<script>alert(1)</script>"
                          :description "<img src=x onerror=alert(2)>"))]
    (is (not (str/includes? body "<script>alert(1)</script>")))
    (is (not (str/includes? body "<img src=x onerror=alert(2)>")))
    (is (str/includes? body "&lt;script&gt;alert(1)&lt;/script&gt;"))
    (is (str/includes? body "&lt;img src=x onerror=alert(2)&gt;"))))
