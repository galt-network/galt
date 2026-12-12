(ns galt.core.adapters.presentation-helpers-test
  (:require
   [clojure.string :as str]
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

(deftest safe-markdown-keeps-formatting-but-escapes-raw-html
  (let [rendered (str (helpers/render-safe-markdown
                       "**Sound** money\n\n<script>alert(1)</script>"))]
    (is (str/includes? rendered "<strong>Sound</strong>"))
    (is (not (str/includes? rendered "<script>alert(1)</script>")))
    (is (str/includes? rendered "&lt;script>alert(1)&lt;/script>"))))
