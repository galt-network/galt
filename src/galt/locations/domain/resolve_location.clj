(ns galt.locations.domain.resolve-location
  (:require
   [clojure.string :as str]
   [galt.core.adapters.number-helpers :refer [->int]]
   [galt.locations.domain.location-repository :as lr]))

(defn- safe-parse-double
  [v]
  (cond
    (number? v) (double v)
    (and (string? v) (not (str/blank? v)))
    (try
      (parse-double (str/trim v))
      (catch Exception _ nil))
    :else nil))

(defn resolve-location
  "Resolves submitted Location form parameters into a Location value.

  Accepts a Country code, a City id, a Location name and numeric latitude and
  longitude fallbacks. Falls back to the City's or Country's stored coordinates
  and name. Returns nil when the fields are cleared or empty so callers never
  create an empty Location row."
  [location-repo params]
  (let [country-code (not-empty (some-> (:country-code params) str/trim))
        city-id (->int (:city-id params))
        raw-name (not-empty (some-> (:location-name params) str/trim))
        lat (safe-parse-double (:latitude params))
        lng (safe-parse-double (:longitude params))
        country (when (and location-repo country-code)
                  (let [c (lr/find-country-by-code location-repo country-code)]
                    (when (:code c) c)))
        city (when (and location-repo city-id)
               (let [c (lr/find-city-by-id location-repo city-id)]
                 (when (:id c) c)))
        final-lat (or lat (:latitude city) (:latitude country))
        final-lng (or lng (:longitude city) (:longitude country))
        final-country-code (or country-code (:country-code city))
        final-name (or raw-name
                       (:name city)
                       (:name country)
                       (when (and (number? final-lat) (number? final-lng))
                         (format "%.4f, %.4f" final-lat final-lng)))]
    (when (and final-name (number? final-lat) (number? final-lng))
      {:name final-name
       :latitude final-lat
       :longitude final-lng
       :country-code final-country-code
       :city-id city-id})))
