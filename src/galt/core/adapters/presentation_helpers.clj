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

(defn render-safe-markdown
  "Markdown for user-entered Profile descriptions. Raw HTML is escaped before
  parsing so a description can never inject scripts or markup. `>` is left
  alone because Markdown uses it for blockquotes."
  [s]
  (hiccup2.core/raw (markdown.core/md-to-html-string
                     (str/escape (str s) {\& "&amp;" \< "&lt;"}))))
