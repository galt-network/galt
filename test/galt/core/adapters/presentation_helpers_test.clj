(ns galt.core.adapters.presentation-helpers-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is]]
   [galt.core.adapters.presentation-helpers :as helpers]
   [hiccup2.core :as h]))

(defn- rendered
  ([markdown]
   (rendered markdown nil))
  ([markdown resolver]
   (str (h/html (helpers/render-markdown markdown resolver)))))

(defn- rendered-with-images
  [markdown markdown-images]
  (rendered markdown (helpers/markdown-image-resolver markdown-images #(str "https://cdn.test/" %))))

(deftest markdown-resolves-only-mapped-relative-images
  (let [markdown (str "![Local](assets/pic.png) "
                      "![Reference][ref] "
                      "![Unmatched](assets/other.png) "
                      "![Remote](https://example.com/remote.png) "
                      "[Link](assets/pic.png)\n\n"
                      "[ref]: assets/ref%20pic.png")
        html (rendered-with-images
              markdown
              {"assets/pic.png" "public/pic.png"
               "assets/ref%20pic.png" "public/ref.png"
               "https://example.com/remote.png" "public/should-not-use.png"})]
    (is (str/includes? html "src=\"https://cdn.test/public/pic.png\""))
    (is (str/includes? html "src=\"https://cdn.test/public/ref.png\""))
    (is (str/includes? html "src=\"assets/other.png\""))
    (is (str/includes? html "src=\"https://example.com/remote.png\""))
    (is (not (str/includes? html "should-not-use")))
    (is (str/includes? html "href=\"assets/pic.png\""))
    (is (not (str/includes? html "href=\"https://cdn.test/public/pic.png\"")))))

(deftest markdown-without-an-image-map-renders-as-before
  (is (= (rendered "![Pic](assets/pic.png)") (rendered-with-images "![Pic](assets/pic.png)" nil))))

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

(deftest markdown-renders-a-blockquote-following-a-list
  (let [description "Resistant to tampering"
        quote "“A blockchain is a chain of blocks that contain information.” — Common technical definition"]
    (is (= (str "<div><ul><li>" description "</li></ul>"
                "<blockquote><p>" quote "</p></blockquote></div>")
           (rendered (str "- " description "\n\n> " quote))))))

(deftest markdown-keeps-formatting-but-escapes-raw-html
  (let [html (rendered "**Sound** money\n\n<script>alert(1)</script>")]
    (is (str/includes? html "<strong>Sound</strong>"))
    (is (not (str/includes? html "<script>alert(1)</script>")))
    (is (str/includes? html "&lt;script&gt;alert(1)&lt;/script&gt;"))
    (is (not (str/includes? html "No default renderer")))))

(deftest markdown-allows-ordinary-links-and-images
  (let [html (rendered (str "[Example](https://example.com) [Relative](/users/1) "
                            "[Hash](#about) [Mail](mailto:ada@example.com) "
                            "![Alt](/images/ada.png)"))]
    (is (str/includes? html "href=\"https://example.com\""))
    (is (str/includes? html "href=\"/users/1\""))
    (is (str/includes? html "href=\"#about\""))
    (is (str/includes? html "href=\"mailto:ada@example.com\""))
    (is (str/includes? html "src=\"/images/ada.png\""))))

(deftest markdown-rejects-dangerous-link-and-image-schemes
  (let [html (rendered (str "[Click](javascript:alert(1)) "
                            "[Encoded](javascript&colon;alert(1)) "
                            "[VBS](vbscript:msgbox(1)) "
                            "![Pixel](data:image/svg+xml;base64,PHN2Zz4=)"))]
    (is (not (str/includes? html "javascript:")))
    (is (not (str/includes? html "vbscript:")))
    (is (not (str/includes? html "data:image")))
    (is (str/includes? html ">Click</a>"))
    (is (str/includes? html ">VBS</a>"))))

(deftest markdown-cannot-inject-attributes-through-link-urls-or-titles
  (let [html (rendered (str "[Quoted](http://a/'onmouseover='alert(1)) "
                            "[Title](/safe x onmouseover=alert(1))"))]
    (is (not (re-find #"<[^>]*\sonmouseover=" html)))
    (is (not (str/includes? html "javascript:")))))

(deftest markdown-does-not-build-code-tags-from-fence-languages
  (let [html (rendered "```\"><script>alert(1)</script>\nhi\n```")]
    (is (not (str/includes? html "<script>")))
    (is (str/includes? html "<pre><code>hi"))))
