(ns galt.locations.adapters.presentation
  (:require
    [galt.core.views.datastar-helpers :refer [d*-backend-action js-regex]]))

(def ^:private field-classes
  ["w-full" "px-3.5" "py-2.5" "rounded" "bg-surface-container-lowest" "border"
   "border-border-subtle" "text-on-surface" "font-body" "text-body-md"
   "placeholder:text-text-muted" "focus:border-primary" "focus:outline-none"])

(def ^:private label-classes
  ["font-label" "text-label-sm" "uppercase" "text-on-surface-variant"])

(defn dropdown-content
  [content]
  [:div {:id "options-content"} content])

(defn country-option
  [c selected?]
  [:option {:value (:code c) :selected selected?}
   (str (:emoji c) " " (:name c))])

(defn- country-field
  [countries location output-params]
  [:div {:class ["flex" "flex-col" "gap-1.5"]}
   [:label {:class label-classes :for "country-code"} "Country"]
   [:div {:class ["flex" "gap-2"]}
    [:select {:id "country-code"
              :class (conj field-classes "appearance-auto")
              :name (:country-code output-params)
              :data-bind "country-code"
              :data-on:change (d*-backend-action "/locations/coordinates"
                                                 :get
                                                 {:type "country"}
                                                 {:filter-signals {:exclude (js-regex "/files/")}})}
     [:option {:value ""} "Choose a country"]
     (map (fn [c] (country-option c (= (:code c) (:country-code location)))) countries)]
    [:button {:type "button"
              :class ["px-4" "py-2.5" "rounded-lg" "shrink-0" "cursor-pointer"
                      "bg-surface-container-high" "hover:bg-surface-container-highest"
                      "border" "border-border" "text-text-primary" "font-label"
                      "text-label-sm" "uppercase" "transition-colors"]
              :data-on:click "$country-code = undefined"}
     "Clear"]]])

(defn- city-field
  [location output-params]
  [:div {:class ["flex" "flex-col" "gap-1.5"]}
   [:label {:class label-classes :for "city-search"} "City"]
   [:div {:id "city-dropdown" :class ["relative" "z-[1000]"]}
    [:input {:id "city-search"
             :class field-classes
             :placeholder "Type to search"
             :autocomplete "off"
             :value (:name location)
             :data-bind "search"
             :data-on:input__debounce.500ms
             (d*-backend-action "/locations/search-cities"
                                :get
                                {}
                                {:filter-signals {:include (js-regex "/search|country-code/")}})
             :data-on:focus "$show-results = true; $final-value = null"
             :data-on:click__outside "$show-results = false"}]
    [:div {:id "dropdown-menu"
           :role "menu"
           :class ["absolute" "top-full" "left-0" "right-0" "z-[1000]" "mt-1" "max-h-64"
                   "overflow-y-auto" "rounded" "border" "border-border"
                   "bg-surface-container-lowest" "shadow-xl"]
           :data-class:hidden "!($show-results && !$final-value)"}
     (dropdown-content (list))]]
   [:input {:type "hidden" :id "city-id" :name (:city-id output-params) :data-bind "city-id"}]
   [:input {:type "hidden" :id "latitude" :name (:latitude output-params) :data-bind "latitude"
            :value (:latitude location)}]
   [:input {:type "hidden" :id "longitude" :name (:longitude output-params) :data-bind "longitude"
            :value (:longitude location)}]
   [:input {:type "hidden" :id "location-name" :name (:location-name output-params)
            :data-attr "{value: $search}"}]])

(defn dropdown-search
  [countries location output-params]
  [:div {:class ["flex" "flex-col" "gap-4"]}
   (country-field countries location output-params)
   (city-field location output-params)])

(defn dropdown-item
  [{:keys [name extra value]}]
  [:div {:role "menuitem"
         :class ["flex" "justify-between" "gap-4" "px-4" "py-2" "cursor-pointer"
                 "text-on-surface" "font-body" "text-body-md" "hover:bg-surface-container-high"]
         :data-on:click
         (str "$search = '" name "'; $show-results = false;"
              (d*-backend-action "/locations/coordinates"
                                 :get
                                 {:type "city" :id value}
                                 {:filter-signals {:exclude (js-regex "/files/")}}))}
   name
   [:span {:class ["text-text-muted"]} extra]])

(defn searchable-map
  [{:keys [countries location output-params]}]
  [:div
   (dropdown-search countries location output-params)
   [:div {:id "map"
          :class ["rounded" "overflow-hidden" "border" "border-border-subtle"]
          :style {:height "400px"}
          :data-effect "if ($latitude && $longitude && window.galtMoveMarker) { galtMoveMarker($latitude, $longitude) }"
          :data-on:update-coordinates "$latitude = evt.detail[0]; $longitude = evt.detail[1]"}]])
