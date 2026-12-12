(ns galt.locations.adapters.picker-test
  (:require
   [clojure.java.io :as io]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.core.infrastructure.web.helpers :as web-helpers]
   [galt.locations.adapters.picker :as picker]))

(def ^:private countries
  [{:code "EE" :emoji "🇪🇪" :name "Estonia" :latitude 58.5953 :longitude 25.0136}
   {:code "CH" :emoji "🇨🇭" :name "Switzerland" :latitude 46.8182 :longitude 8.2275}])

(def ^:private values
  {:country-code "EE"
   :city-id "42"
   :location-name "Tartu"
   :latitude "58.3776"
   :longitude "26.7290"})

(defn- render
  [model]
  (web-helpers/render-html (picker/location-picker model)))

(deftest renders-country-city-hidden-fields-readout-and-clear-action
  (let [html (render {:countries countries
                      :values values
                      :map-id "event-edit-map"
                      :map-height-classes ["h-64" "sm:h-72"]})]
    (testing "country select"
      (is (str/includes? html "Country"))
      (is (str/includes? html "Estonia"))
      (is (str/includes? html "Switzerland"))
      (is (str/includes? html "id=\"country-code\""))
      (is (str/includes? html "data-bind=\"country-code\"")))

    (testing "debounced searchable city input"
      (is (str/includes? html "id=\"city-search\""))
      (is (str/includes? html "value=\"Tartu\""))
      (is (str/includes? html "data-on:input__debounce.400ms"))
      (is (str/includes? html "/locations/search-cities")))

    (testing "hidden form fields"
      (is (str/includes? html "name=\"city-id\""))
      (is (str/includes? html "name=\"location-name\""))
      (is (str/includes? html "name=\"latitude\""))
      (is (str/includes? html "name=\"longitude\""))
      (is (not (re-find #"</?<>" html))))

    (testing "live coordinate readout and clear action"
      (is (str/includes? html "58.3776, 26.7290"))
      (is (str/includes? html "id=\"coords-readout\""))
      (is (str/includes? html "Clear location")))

    (testing "Leaflet map mounts the shared browser script"
      (is (str/includes? html "id=\"event-edit-map\""))
      (is (str/includes? html "sm:h-72"))
      (is (str/includes? html "window.GaltLocationMap"))
      (is (str/includes? html "syncEdit")))))

(deftest a-coordinate-readout-without-a-pin-says-so
  (let [html (render {:countries countries
                      :values {:country-code "" :city-id "" :location-name ""
                               :latitude "" :longitude ""}})]
    (is (str/includes? html "No pin placed"))
    (is (str/includes? html "Clear location"))))

(deftest an-optional-privacy-notice-is-rendered-only-when-given
  (let [notice "Your location is shown with your name on the Connect map."]
    (is (str/includes? (render {:countries countries
                                :values values
                                :privacy-notice notice})
                       notice))
    (is (not (str/includes? (render {:countries countries :values values})
                            notice)))))

(deftest a-privacy-notice-slot-accepts-arbitrary-hiccup
  (let [html (render {:countries countries
                      :values values
                      :privacy-notice [:div {:id "custom-privacy"} "Custom notice"]})]
    (is (str/includes? html "id=\"custom-privacy\""))
    (is (str/includes? html "Custom notice"))
    (is (not (str/includes? html "<p class=\"font-body text-body-sm text-text-muted\"><div")))))

(deftest an-optional-heading-can-be-provided
  (is (str/includes? (render {:countries countries
                              :values values
                              :heading "Location"})
                     ">Location<"))
  (is (not (str/includes? (render {:countries countries :values values})
                          "font-headline"))))

(deftest mounts-with-a-generic-map-id-and-default-height
  (let [html (render {:countries countries :values values})]
    (is (str/includes? html "id=\"location-edit-map\""))
    (is (str/includes? html "h-64"))
    (is (not (str/includes? html "event-edit-map")))))

(deftest initial-signals-bind-saved-location-values
  (is (= {:country-code "EE"
          :city-id "42"
          :search "Tartu"
          :latitude "58.3776"
          :longitude "26.7290"
          :show-results false}
         (picker/initial-signals values)))
  (is (= {:country-code ""
          :city-id ""
          :search ""
          :latitude ""
          :longitude ""
          :show-results false}
         (picker/initial-signals {}))))

(deftest head-tags-load-leaflet-1-9-4-and-the-shared-map-script
  (let [tags (picker/head-tags)
        html (web-helpers/render-html (into [:div] tags))]
    (is (str/includes? html "leaflet@1.9.4/dist/leaflet.css"))
    (is (str/includes? html "leaflet@1.9.4/dist/leaflet.js"))
    (is (str/includes? html "/assets/js/location-map.js"))
    (is (not (str/includes? html "scittle")))
    (is (not (str/includes? html "leaflet@2")))))

(deftest the-shared-map-script-is-present-and-exposes-the-generic-global
  (let [script (slurp (io/resource "public/js/location-map.js"))]
    (is (str/includes? script "window.GaltLocationMap"))
    (is (str/includes? script "initEdit"))
    (is (str/includes? script "syncEdit"))
    (is (str/includes? script "initView"))
    (is (not (str/includes? script "GaltEventMap")))))
