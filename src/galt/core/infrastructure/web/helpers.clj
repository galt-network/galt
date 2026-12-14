(ns galt.core.infrastructure.web.helpers
  (:require
    [clojure.string :as str]
    [galt.core.adapters.view-models :as core-view-models]
    [galt.core.views.layout :as layout]
    [galt.core.views.new-layout :as new-layout]
    [hiccup2.core :as h]
    [starfederation.datastar.clojure.api :as d*]
    [charred.api :as charred]
    [clojure.walk]
    [hiccup.page]))

(defn safe-parse-uuid
  "Parse a UUID or a string UUID, returning nil for blank or malformed input."
  [value]
  (cond
    (uuid? value) value
    (and (string? value) (not (str/blank? value)))
    (try
      (parse-uuid (str/trim value))
      (catch Exception _ nil))
    :else nil))

(defn no-layout [req content] (content req))

(defn render-html-page
  [hiccup]
  (-> (h/html (:html5 hiccup.page/doctype) hiccup) str))

(defn render-html
  [hiccup]
  (-> hiccup (h/html ,,,) (str ,,,)))

(defn layout-for-content
  ([layout-view base-model additional-props-or-content]
   (layout-view (merge
                  base-model
                  (if (map? additional-props-or-content)
                    additional-props-or-content
                    {:content additional-props-or-content}))))
  ([layout-view base-model additional-props-or-content _req]
   (layout-for-content layout-view base-model additional-props-or-content)))

(defn- shell-model
  [layout-model legacy-assets?]
  (let [navbar (:navbar layout-model)]
    (assoc layout-model
           :user (:user navbar)
           :admin? (:admin? navbar)
           :signed-in? (:signed-in? navbar)
           :legacy-assets? legacy-assets?)))

(defn with-layout
  [deps handler]
  (fn [req]
    (let [locale (or (:locale req) :en)
          deps (assoc deps :locale locale)
          layout-model (core-view-models/layout-model deps req)]
      (handler (merge deps
                      {:layout (partial layout-for-content
                                        new-layout/main-layout
                                        (shell-model layout-model true))
                       :navbar layout/navbar
                       :content layout/content
                       :update-layout-model (fn [req] (core-view-models/layout-model deps req))
                       :layout-model layout-model}) req))))

(defn with-new-layout
  [deps handler]
  (fn [req]
    (let [locale (or (:locale req) :en)
          deps (assoc deps :locale locale)
          layout-model (core-view-models/layout-model deps req)]
      (handler (merge deps
                      {:layout (partial layout-for-content
                                        new-layout/main-layout
                                        (shell-model layout-model false))
                       :signed-in? (get-in layout-model [:navbar :signed-in?])})
               req))))

(def ^:private bufSize 1024)
(def read-json (charred/parse-json-fn {:async? false :bufsize bufSize}))
(def ->json charred/write-json-str)

(defn get-signals [req]
  (some-> req d*/get-signals read-json clojure.walk/keywordize-keys))

(comment
  (charred/write-json-str {:hello "World"}))
