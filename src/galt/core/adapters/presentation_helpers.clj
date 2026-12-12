(ns galt.core.adapters.presentation-helpers
  (:require
    [clojure.string :as str]
    [markdown.core]
    [hiccup2.core]))

(def default-user-avatar
  "Public path of the standard portrait used when a User has no avatar."
  "/assets/images/default-user-avatar.png")

(defn user-avatar-url
  "Resolve a User avatar key through the asset URL helper, falling back to the
  standard default User avatar when the User has no avatar or the key cannot
  be resolved. Absolute URLs pass through the asset URL helper unchanged."
  [asset-url avatar]
  (cond
    (str/blank? avatar) default-user-avatar
    (nil? asset-url) avatar
    :else (or (asset-url avatar) default-user-avatar)))

(defn render-markdown
  [s]
  (hiccup2.core/raw (markdown.core/md-to-html-string s)))

(def ^:private safe-link-schemes #{"http" "https" "mailto"})

(defn- safe-url?
  "True for relative, fragment and mailto/http/https URLs. Control characters
  and whitespace are ignored while looking for the scheme, matching how browsers
  normalise a URL. Every other explicit scheme is rejected."
  [url]
  (let [cleaned (-> (str url)
                    (str/replace #"[\u0000-\u0020\u007f]" "")
                    str/lower-case)]
    (or (str/blank? cleaned)
        (str/starts-with? cleaned "/")
        (str/starts-with? cleaned "#")
        (str/starts-with? cleaned "?")
        (not (re-find #"^[a-z][a-z0-9+.-]*:" cleaned))
        (contains? safe-link-schemes
                   (second (re-find #"^([a-z][a-z0-9+.-]*):" cleaned))))))

(defn- attr-value
  [tag attribute]
  (second (re-find (re-pattern (str "(?i)" attribute "=['\"]([^'\"]*)['\"]"))
                   tag)))

(defn- sanitize-anchor
  [tag]
  (let [href (attr-value tag "href")]
    (if (and href (safe-url? href))
      (str "<a href='" href "'>")
      "<a>")))

(defn- sanitize-image
  [tag]
  (let [src (attr-value tag "src")
        alt (or (attr-value tag "alt") "")]
    (if (and src (safe-url? src))
      (str "<img src=\"" src "\" alt=\"" alt "\" />")
      (str "<img alt=\"" alt "\" />"))))

(defn- sanitize-html
  "Rebuilds Markdown's anchor and image tags with only a checked URL (and alt).
  This also drops unsafe title attributes, which Markdown emits unquoted."
  [html]
  (-> html
      (str/replace #"(?i)<a\s[^>]*>" sanitize-anchor)
      (str/replace #"(?i)<img\s[^>]*>" sanitize-image)))

(defn render-safe-markdown
  "Markdown for user-entered Profile descriptions. HTML-significant characters
  are escaped before parsing, then generated link and image URLs are rebuilt
  with a scheme allowlist so javascript:, data:, vbscript: and other unsafe
  schemes can never reach the page. `>` is left alone because Markdown uses it
  for blockquotes."
  [s]
  (hiccup2.core/raw
   (-> (str/escape (str s) {\& "&amp;" \< "&lt;" \' "&#39;" \" "&quot;"})
       markdown.core/md-to-html-string
       sanitize-html)))
