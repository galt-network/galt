(ns galt.locations.adapters.picker
  (:require
   [cheshire.core :as json]
   [galt.core.views.datastar-helpers :refer [d*-backend-action js-regex]]
   [galt.core.views.new-layout :as layout]
   [galt.core.views.maps :as maps]
   [galt.locations.adapters.presentation :as location-views]
   [galt.shared.translation :as translation]))

(def ^:private label-classes
  ["block" "font-label" "text-label-sm" "uppercase" "tracking-wider" "text-on-surface-variant"])

(def ^:private input-classes
  ["w-full" "px-3.5" "py-2.5" "rounded" "bg-surface-container-lowest"
   "border" "border-border-subtle" "focus:border-primary" "focus:outline-none"
   "font-body" "text-body-md" "text-on-surface" "placeholder:text-text-muted"
   "transition-colors"])

(defn initial-signals
  "Datastar signals for a Location picker, seeded from saved Location values."
  [values]
  {:country-code (or (:country-code values) "")
   :city-id (or (:city-id values) "")
   :search (or (:location-name values) "")
   :latitude (or (:latitude values) "")
   :longitude (or (:longitude values) "")
   :show-results false})

(defn- format-coords-preview
  [t lat lng]
  (let [lat-n (some-> lat not-empty parse-double)
        lng-n (some-> lng not-empty parse-double)]
    (if (and lat-n lng-n)
      (format "%.4f, %.4f" lat-n lng-n)
      (t :locations/no-pin))))

(defn- country-field
  [t countries values]
  [:div {:class ["space-y-1.5"]}
   [:label {:for "country-code" :class label-classes} (t :locations/country)]
   [:select {:id "country-code"
             :name "country-code"
             :data-bind "country-code"
             :data-on:change (str "if (!$country-code) { $city-id = ''; $search = ''; $latitude = ''; $longitude = ''; } "
                                  "else { $city-id = ''; "
                                  (d*-backend-action "/locations/coordinates"
                                                     :get
                                                     {:type "country"}
                                                     {:filter-signals {:include (js-regex "/^country-code$/")}})
                                  " }")
             :class (conj input-classes "appearance-auto")}
    [:option {:value ""} (t :locations/choose-country)]
    (for [c countries]
      (location-views/country-option c (= (:code c) (:country-code values))))]])

(defn- city-field
  [t values]
  [:div {:class ["space-y-1.5"]
         :data-on:click__outside "$show-results = false"}
   [:label {:for "city-search" :class label-classes} (t :locations/city)]
   [:div {:id "city-dropdown" :class ["relative" "z-20"]}
    [:span {:class ["pointer-events-none" "absolute" "left-3" "top-1/2" "-translate-y-1/2" "text-text-muted"]}
     (layout/icon ["text-[18px]"] "location_city")]
    [:input {:id "city-search"
             :type "text"
             :autocomplete "off"
             :placeholder (t :locations/search-cities-placeholder)
             :value (:location-name values)
             :data-bind "search"
             :data-on:input__debounce.400ms (d*-backend-action "/locations/search-cities"
                                                              :get
                                                              {}
                                                              {:filter-signals {:include (js-regex "/^(search|country-code)$/")}})
             :data-on:focus "$show-results = true"
             :class (into input-classes ["pl-10"])}]
    [:div {:id "dropdown-menu"
           :role "menu"
           :data-show "$show-results"
           :class ["absolute" "top-full" "left-0" "right-0" "z-30" "mt-1"
                   "max-h-64" "overflow-y-auto" "rounded-lg" "border" "border-border"
                   "bg-surface-container-lowest" "shadow-xl"]}
     (location-views/dropdown-content (list))]]])

(defn- hidden-fields
  [values]
  (list [:input {:type "hidden" :id "city-id" :name "city-id"
                 :value (:city-id values) :data-attr:value "$city-id"}]
        [:input {:type "hidden" :id "location-name" :name "location-name"
                 :value (:location-name values) :data-attr:value "$search"}]
        [:input {:type "hidden" :id "latitude" :name "latitude"
                 :value (:latitude values) :data-attr:value "$latitude"}]
        [:input {:type "hidden" :id "longitude" :name "longitude"
                 :value (:longitude values) :data-attr:value "$longitude"}]))

(defn- pin-editor
  [t values map-id map-height-classes]
  (let [map-id (or map-id "location-edit-map")
        no-pin-js (json/generate-string (t :locations/no-pin))]
    [:div {:class ["space-y-2"]}
     [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-2"]}
      [:div {:class ["flex" "flex-wrap" "items-baseline" "gap-x-2" "gap-y-0.5"]}
       [:span {:class label-classes} (t :locations/pin-location)]
       [:span {:class ["font-body" "text-body-sm" "text-text-muted"]}
        (t :locations/pin-hint)]]
      [:div {:class ["flex" "items-center" "gap-3"]}
       [:span {:id "coords-readout"
               :class ["font-label" "text-label-xs" "text-secondary" "tabular-nums"]
               :data-text (str "($latitude !== '' && $latitude != null && $longitude !== '' && $longitude != null) ? `${Number($latitude).toFixed(4)}, ${Number($longitude).toFixed(4)}` : " no-pin-js)}
        (format-coords-preview t (:latitude values) (:longitude values))]
       [:button {:type "button"
                 :data-show "$country-code !== '' || $search !== '' || $latitude !== '' || $longitude !== ''"
                 :data-on:click "$country-code = ''; $city-id = ''; $search = ''; $latitude = ''; $longitude = ''; $show-results = false"
                 :class ["font-label" "text-label-xs" "uppercase" "tracking-wider"
                         "text-text-muted" "hover:text-status-error" "transition-colors" "cursor-pointer"]}
        (t :locations/clear-location)]]]
     [:div {:id map-id
            :class (into ["w-full" "rounded-lg" "overflow-hidden"
                          "border" "border-border-subtle" "z-0"]
                         (or map-height-classes ["h-64"]))
            :data-lat (:latitude values)
            :data-lng (:longitude values)
            :data-effect "window.GaltLocationMap && window.GaltLocationMap.syncEdit(el, $latitude, $longitude, Boolean($city-id || $search))"
            :data-on:update-coordinates "$latitude = String(evt.detail[0]); $longitude = String(evt.detail[1])"}
      (maps/map-fallback (t :locations/map-fallback))]]))

(defn location-picker
  "Shared Tailwind + Datastar + Leaflet Location picker.

  Options:
  - :countries          Countries to list in the select.
  - :values             Saved form values (:country-code :city-id :location-name
                        :latitude :longitude).
  - :heading            Optional section heading.
  - :privacy-notice     Optional notice string or Hiccup node rendered below the map.
  - :map-id             DOM id for the map element.
  - :map-height-classes Static Tailwind height classes for the map."
  [{:keys [countries values heading privacy-notice map-id map-height-classes translator locale]}]
  (let [t (translation/translator-fn translator locale)]
    [:div {:class ["space-y-4"]}
     (when heading
       [:h2 {:class ["font-headline" "text-headline-sm" "text-text-primary"]} heading])
     [:div {:class ["grid" "grid-cols-1" "sm:grid-cols-2" "gap-4"]}
      (country-field t countries values)
      (city-field t values)]
     (hidden-fields values)
     (pin-editor t values map-id map-height-classes)
     (when privacy-notice
       (if (string? privacy-notice)
         [:p {:class ["font-body" "text-body-sm" "text-text-muted"]} privacy-notice]
         privacy-notice))]))
