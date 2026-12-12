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

(deftest safe-markdown-allows-ordinary-links-and-images
  (let [rendered (str (helpers/render-safe-markdown
                       (str "[Example](https://example.com) [Relative](/users/1) "
                            "[Hash](#about) [Mail](mailto:ada@example.com) "
                            "![Alt](/images/ada.png)")))]
    (is (str/includes? rendered "href='https://example.com'"))
    (is (str/includes? rendered "href='/users/1'"))
    (is (str/includes? rendered "href='#about'"))
    (is (str/includes? rendered "href='mailto:ada@example.com'"))
    (is (str/includes? rendered "src=\"/images/ada.png\""))))

(deftest safe-markdown-rejects-dangerous-link-and-image-schemes
  (let [rendered (str (helpers/render-safe-markdown
                       (str "[Click](javascript:alert(1)) "
                            "[VBS](vbscript:msgbox(1)) "
                            "![Pixel](data:image/svg+xml;base64,PHN2Zz4=)")))]
    (is (not (str/includes? rendered "javascript:")))
    (is (not (str/includes? rendered "vbscript:")))
    (is (not (str/includes? rendered "data:image")))
    (is (str/includes? rendered "Click"))
    (is (str/includes? rendered "VBS"))))

(deftest safe-markdown-cannot-inject-attributes-through-link-urls-or-titles
  (let [rendered (str (helpers/render-safe-markdown
                       (str "[Quoted](http://a/'onmouseover='alert(1)) "
                            "[Title](/safe x onmouseover=alert(1))")))]
    (is (not (re-find #"\sonmouseover=" rendered)))
    (is (not (str/includes? rendered "javascript:")))))
