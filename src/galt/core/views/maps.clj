(ns galt.core.views.maps
  (:require
   [cheshire.core :as json]
   [clojure.string :as str]
   [galt.core.views.new-layout :as layout]
   [hiccup.util :as hu]))

(def ^:private leaflet-js
  {:url "https://cdn.jsdelivr.net/npm/leaflet@2.0.0-beta.6/dist/leaflet.js"
   :integrity "sha384-DjSY//t/UKdekxAlB4SJcjcIqTSl/J3Rp5lH0XOWretH2GU3T6hNwIGtLYUqrack"})

(defn leaflet-head-tags
  "Head tags for every page with a 2D map: Leaflet 2, pinned and SRI-checked as an ES
  module, and the shared script that mounts `location-map` and the Location picker."
  []
  [[:link {:rel "stylesheet"
           :href "https://cdn.jsdelivr.net/npm/leaflet@2.0.0-beta.6/dist/leaflet.css"
           :integrity "sha384-xcQ/xSTdzhu5K87RIDyiHeA3HmOOpHElaY+7NQ2nxKzYy39LR9GWwyQ37yVV23b1"
           :crossorigin "anonymous"}]
   ;; import maps must be inline, raw JSON, and come before the module that imports "leaflet"
   [:script {:type "importmap"}
    (hu/raw-string
     (json/generate-string
      {:imports {"leaflet" (:url leaflet-js)}
       :integrity {(:url leaflet-js) (:integrity leaflet-js)}}))]
   [:script {:type "module" :src "/assets/js/location-map.js"}]])

(defn map-fallback
  "What a map element says until its map is mounted, and for good when Leaflet or
  JavaScript never arrives."
  [text]
  [:div {:data-map-fallback true
         :class ["flex" "h-full" "items-center" "justify-center" "px-4" "text-center"
                 "font-body" "text-body-sm" "text-text-muted"]}
   text])

(def ^:private coordinates-badge-classes
  ["absolute" "top-3" "right-3" "z-20" "inline-flex" "items-center"
   "pointer-events-none" "gap-1.5" "px-2.5" "py-1"
   "bg-surface-container-lowest/90" "border-border-subtle" "rounded-md"
   "border" "shadow-sm" "backdrop-blur-md"])

(defn coordinates-label
  "A Location's coordinates as a short label, or nil when it has none."
  [{:keys [latitude longitude]}]
  (when (and (number? latitude) (number? longitude))
    (format "%.4f, %.4f" (double latitude) (double longitude))))

(defn location-map
  "A read-only map of one Location, in a container with class `class`.

  Returns the map element and its coordinates badge, so the caller gives them a
  `relative` parent. Nil when the Location has no coordinates."
  [{:keys [id class aria-label location title subtitle]}]
  (when-let [coordinates (coordinates-label location)]
    (list
     [:div {:id id
            :class class
            :role "region"
            :aria-label aria-label
            :data-lat (str (:latitude location))
            :data-lng (str (:longitude location))
            :data-title (or title "")
            :data-subtitle (or subtitle "")
            :data-effect "window.GaltLocationMap && window.GaltLocationMap.initView(el)"}
      (map-fallback (->> [title subtitle coordinates]
                         (remove str/blank?)
                         (str/join " · ")))]
     [:div {:class coordinates-badge-classes}
      (layout/icon ["text-sm" "text-primary-fixed"] "my_location")
      [:span {:class ["font-label" "text-label-xs" "text-secondary" "tabular-nums"]}
       coordinates]])))
