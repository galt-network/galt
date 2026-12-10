(ns galt.users.adapters.presentation.edit-profile-test
  (:require
    [clojure.string :as str]
    [clojure.test :refer [deftest is]]
    [galt.core.infrastructure.web.helpers :as web-helpers]
    [galt.users.adapters.presentation.edit-profile :as edit-profile]))

(deftest profile-form-says-the-location-is-shown-on-connect
  (let [html (web-helpers/render-html
              (edit-profile/present {:form {:action-target "/users/me"
                                            :action-method :post
                                            :action-name "Save"}
                                     :countries []
                                     :user {}
                                     :location nil}))]
    (is (str/includes? html "Your location is shown with your name on the Connect map."))))
