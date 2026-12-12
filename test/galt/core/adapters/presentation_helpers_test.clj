(ns galt.core.adapters.presentation-helpers-test
  (:require
   [clojure.test :refer [deftest is]]
   [galt.core.adapters.presentation-helpers :as helpers]))

(deftest the-default-user-avatar-is-the-public-image-path
  (is (= "/assets/images/default-user-avatar.png"
         helpers/default-user-avatar)))

(deftest user-avatar-url-resolves-custom-keys-through-the-asset-url-helper
  (is (= "https://assets.test/public/ada.png"
         (helpers/user-avatar-url #(str "https://assets.test/" %) "public/ada.png"))))

(deftest user-avatar-url-falls-back-to-the-default-user-avatar
  (is (= helpers/default-user-avatar
         (helpers/user-avatar-url #(str "https://assets.test/" %) nil)))
  (is (= helpers/default-user-avatar
         (helpers/user-avatar-url #(str "https://assets.test/" %) "")))
  (is (= helpers/default-user-avatar
         (helpers/user-avatar-url (constantly nil) "missing-key")))
  (is (= "public/ada.png"
         (helpers/user-avatar-url nil "public/ada.png"))
      "a missing asset-url helper keeps the stored key"))
