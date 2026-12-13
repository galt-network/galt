(ns galt.core.views.maps-test
  (:require
   [charred.api :as charred]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [galt.core.infrastructure.web.helpers :as web-helpers]
   [galt.core.views.maps :as maps]))

(def ^:private tallinn
  {:name "Tallinn" :country-name "Estonia" :latitude 59.437 :longitude 24.7536})

(deftest leaflet-head-tags-pin-leaflet-2-with-sri-and-load-the-shared-map-module
  (let [js-url "https://cdn.jsdelivr.net/npm/leaflet@2.0.0-beta.6/dist/leaflet.js"
        html (web-helpers/render-html (into [:div] (maps/leaflet-head-tags)))
        import-map "<script type=\"importmap\">"
        module "<script src=\"/assets/js/location-map.js\" type=\"module\">"]
    (is (str/includes? html "href=\"https://cdn.jsdelivr.net/npm/leaflet@2.0.0-beta.6/dist/leaflet.css\""))
    (is (str/includes? html "integrity=\"sha384-xcQ/xSTdzhu5K87RIDyiHeA3HmOOpHElaY+7NQ2nxKzYy39LR9GWwyQ37yVV23b1\""))
    (is (str/includes? html "crossorigin=\"anonymous\""))
    (testing "the import map is inline raw JSON, SRI-checked and declared before the module that uses it"
      (is (= {"imports" {"leaflet" js-url}
              "integrity" {js-url "sha384-DjSY//t/UKdekxAlB4SJcjcIqTSl/J3Rp5lH0XOWretH2GU3T6hNwIGtLYUqrack"}}
             (some->> (re-find #"<script type=\"importmap\">(.*?)</script>" html)
                      second
                      charred/read-json)))
      (is (< (str/index-of html import-map) (str/index-of html module))))))

(deftest location-map-plots-a-location-and-says-where-without-javascript
  (let [html (web-helpers/render-html
              [:div {:class ["relative"]}
               (maps/location-map {:id "event-view-map"
                                   :class ["h-56"]
                                   :aria-label "Location map for Sats"
                                   :location tallinn
                                   :title "Sats"
                                   :subtitle "Estonia"})])]
    (is (str/includes? html "id=\"event-view-map\""))
    (is (str/includes? html "class=\"h-56\""))
    (is (str/includes? html "aria-label=\"Location map for Sats\""))
    (is (str/includes? html "data-lat=\"59.437\""))
    (is (str/includes? html "data-lng=\"24.7536\""))
    (is (str/includes? html "data-title=\"Sats\""))
    (is (str/includes? html "data-subtitle=\"Estonia\""))
    (is (str/includes? html "GaltLocationMap.initView(el)"))
    (testing "the coordinates are readable in the badge and in the text shown until the map is mounted"
      (is (= 2 (count (re-seq #"59\.4370, 24\.7536" html))))
      (is (str/includes? html "data-map-fallback=\"data-map-fallback\""))
      (is (str/includes? html "Sats · Estonia · 59.4370, 24.7536")))))

(deftest a-location-without-coordinates-has-no-map
  (is (nil? (maps/location-map {:id "event-view-map" :location {:name "Nowhere"}})))
  (is (nil? (maps/location-map {:id "event-view-map" :latitude 1 :longitude 2}))))

(deftest globe-head-tags-pin-globe-gl-on-the-core-script
  (let [html (web-helpers/render-html (into [:div] (maps/globe-head-tags "/assets/js/landing-maps.js")))
        core "/assets/js/galt-globe.js"
        page "/assets/js/landing-maps.js"]
    (is (str/includes? html (str "src=\"" core "\"")))
    (is (str/includes? html "data-globe-url=\"https://cdn.jsdelivr.net/npm/globe.gl@2.46.2/dist/globe.gl.min.js\""))
    (is (str/includes? html "data-globe-integrity=\"sha384-1uolMBZ25k3zJcNwCLEv49+L+m2dZudqAzsoSAJfQTzDCSBxJzrMuZ2dkp/5JKiT\""))
    (is (str/includes? html (str "src=\"" page "\"")))
    (is (< (str/index-of html core) (str/index-of html page)))))

(deftest globe-container-says-what-it-is-until-the-globe-is-drawn
  (let [html (web-helpers/render-html
              (maps/globe {:id "galt-globe"
                           :class ["relative"]
                           :aria-label "Interactive 3D map"
                           :data-effect "GaltLandingMaps.initGlobe(el)"
                           :fallback-text "Interactive 3D Atlas"}))]
    (is (str/includes? html "id=\"galt-globe\""))
    (is (str/includes? html "class=\"relative\""))
    (is (str/includes? html "role=\"region\""))
    (is (str/includes? html "aria-label=\"Interactive 3D map\""))
    (is (str/includes? html "data-effect=\"GaltLandingMaps.initGlobe(el)\""))
    (is (str/includes? html "data-globe-fallback=\"data-globe-fallback\""))
    (is (str/includes? html "Interactive 3D Atlas"))))
