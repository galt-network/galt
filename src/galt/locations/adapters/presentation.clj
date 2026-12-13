(ns galt.locations.adapters.presentation
  (:require
    [galt.core.views.datastar-helpers :refer [d*-backend-action js-regex]]))

(defn dropdown-content
  [content]
  [:div {:id "options-content"} content])

(defn country-option
  [c selected?]
  [:option {:value (:code c) :selected selected?}
   (str (:emoji c) " " (:name c))])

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
