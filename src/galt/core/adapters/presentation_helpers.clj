(ns galt.core.adapters.presentation-helpers
  (:require
    [clojure.string :as str]
    [nextjournal.markdown :as md]))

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

(defn- safe-attrs
  [{:keys [href src title]}]
  (cond-> {}
    (and href (safe-url? href)) (assoc :href href)
    (and src (safe-url? src)) (assoc :src src)
    title (assoc :title title)))

(defn- render-link
  [ctx {:keys [attrs] :as node}]
  (md/into-hiccup [:a (safe-attrs (select-keys attrs [:href :title]))] ctx node))

(defn- render-internal-link
  [_ {:keys [attrs text]}]
  (let [{:keys [href title]} (safe-attrs attrs)]
    [:a (cond-> {:class "internal"}
          href (assoc :href href)
          title (assoc :title title))
     (or text "")]))

(defn- resolve-image-resolver
  [opts]
  (if (fn? opts) opts (:resolve-image opts)))

(defn- relative-image-src?
  [src]
  (and (string? src)
       (not (re-find #"(?i)^https?://" src))
       (not (str/starts-with? src "/"))
       (not (str/starts-with? src "#"))
       (not (str/starts-with? src "?"))
       (not (re-find #"^[A-Za-z][A-Za-z0-9+.-]*:" src))))

(defn- image-renderer
  [resolve-image]
  (fn [ctx {:keys [attrs] :as node}]
    (let [src (:src attrs)
          resolved (when (and resolve-image (relative-image-src? src))
                     (resolve-image src))]
      ((:image md/default-hiccup-renderers)
       ctx
       (assoc node :attrs
              (safe-attrs (cond-> (select-keys attrs [:src :title])
                            resolved (assoc :src resolved))))))))

(defn- render-image
  [ctx node]
  ((image-renderer nil) ctx node))

(defn- render-code
  [_ {:keys [language] :as node}]
  (let [class (when (and language (re-matches #"[A-Za-z0-9_+-]+" language))
                (str "language-" language))]
    [:pre [:code (cond-> {} class (assoc :class class)) (md/node->text node)]]))

(defn- render-html
  [_ node]
  (md/node->text node))

(def ^:private markdown-renderers
  (assoc md/default-hiccup-renderers
         :link render-link
         :internal-link render-internal-link
         :image render-image
         :code render-code
         :html-inline render-html
         :html-block render-html))

(defn markdown-image-resolver
  "Resolve a relative imported markdown image source through a source-to-asset-key
  map and the asset URL helper. Absolute http(s) sources are left untouched."
  [markdown-images asset-url]
  (when (seq markdown-images)
    (fn [src]
      (when (and asset-url (relative-image-src? src))
        (some-> (get markdown-images src) asset-url)))))

(defn render-markdown
  "Markdown for user-entered content. Links and images keep only URLs with a
  safe scheme, raw HTML is shown as escaped text, and code languages cannot
  become tag names. An optional image-source resolver (a function or map with
  :resolve-image) is called only for image nodes."
  ([s] (render-markdown s nil))
  ([s opts]
   (when-not (str/blank? s)
     (let [resolve-image (resolve-image-resolver opts)]
       (->> (md/parse {:disable-inline-formulas true} (str s))
            (md/->hiccup (if resolve-image
                           (assoc markdown-renderers :image (image-renderer resolve-image))
                           markdown-renderers)))))))
