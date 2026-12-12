(ns galt.groups.adapters.presentation
  "Shared presentation helpers for Groups."
  (:require
    [clojure.string :as str]))

(def default-group-avatar
  "Public path of the standard avatar used when a Group has no custom avatar."
  "/assets/images/default-group-avatar.png")

(defn group-avatar-url
  "Resolve a Group avatar key through the asset URL helper, falling back to the
  standard default Group avatar when the Group has no avatar or the key cannot
  be resolved. Absolute URLs pass through the asset URL helper unchanged."
  [asset-url avatar]
  (cond
    (str/blank? avatar) default-group-avatar
    (nil? asset-url) avatar
    :else (or (asset-url avatar) default-group-avatar)))
