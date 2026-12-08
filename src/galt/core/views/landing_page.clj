(ns galt.core.views.landing-page
  (:require
   [charred.api :as charred]
   [galt.core.views.new-layout :as layout])
  (:import
   (java.net URLEncoder)
   (java.nio.charset StandardCharsets)))

(def ^:private headline
  "Coordinate locally. Learn sovereignly. Build without permission.")

(def ^:private lead
  "A high-signal coordination network for bitcoiners and libertarians. Find nearby allies, study open treatises together, and fund local action directly with Bitcoin.")

(def ^:private eyebrow
  "galt.is • Global Alliance for Libertarian Transformation")

(def ^:private footnote
  "Not a social feed • Keep Signal, Telegram, or Nostr • Founding phase")

(defn- encode
  [value]
  (URLEncoder/encode (str value) StandardCharsets/UTF_8))

(defn- city-href
  [{:keys [lat lng label]}]
  (str "/connect?lat=" lat "&lng=" lng "&label=" (encode label)))

(defn- city-point
  [{:keys [id label] :as city}]
  {:id (str "city-" id)
   :kind "city"
   :lat (:lat city)
   :lng (:lng city)
   :label label
   :href (city-href city)})

(defn- country-point
  [{:keys [code] :as country}]
  {:id (str "country-" code)
   :kind "city"
   :lat (:lat country)
   :lng (:lng country)
   :label (:label country)
   :href (city-href country)})

(defn- event-point
  [{:keys [id title] :as event}]
  {:id (str "event-" id)
   :kind "event"
   :lat (:lat event)
   :lng (:lng event)
   :label title
   :href (str "/events/" id)})

(defn points
  [{:keys [cities countries events]}]
  (into (into (mapv city-point cities)
              (map country-point countries))
        (map event-point events)))

(defn- map-signals
  [model]
  {:mapPoints (points model)
   :mapArcs (:arcs model)})

(defn- eyebrow-pill
  []
  [:div {:class ["inline-flex" "self-start" "items-center" "gap-2" "px-3" "py-1"
                 "rounded-full" "bg-primary-container" "border" "border-border-gold/40"
                 "text-primary-fixed"]}
   [:span {:class ["font-label-sm" "text-label-sm" "uppercase" "tracking-widest"]}
    eyebrow]])

(defn- hero-copy
  []
  [:div {:class ["lg:col-span-7" "flex" "flex-col" "gap-6"]}
   (eyebrow-pill)
   [:h1 {:class ["font-headline-lg" "text-display-lg-mobile" "sm:text-display-lg"
                 "text-text-primary" "text-balance"]}
    headline]
   [:p {:class ["font-body-lg" "text-body-lg" "text-on-surface-variant" "max-w-prose" "text-pretty"]}
    lead]
   [:div {:class ["flex" "flex-wrap" "items-center" "gap-4" "pt-1"]}
    [:a {:href "#connect-preview"
         :class ["inline-flex" "items-center" "justify-center" "gap-2" "px-6" "py-3"
                 "bg-primary" "hover:bg-primary-fixed" "text-on-primary" "font-label-md"
                 "text-label-md" "uppercase" "rounded-lg" "transition-colors" "duration-300"]}
     (layout/icon ["text-[18px]"] "explore")
     [:span "Explore Map"]]
    [:a {:href "/learn"
         :class ["inline-flex" "items-center" "justify-center" "gap-2" "px-6" "py-3"
                 "bg-surface-container-high" "hover:bg-surface-container-highest"
                 "border" "border-border-gold/30" "text-text-primary" "font-label-md"
                 "text-label-md" "uppercase" "rounded-lg" "transition-colors" "duration-300"]}
     (layout/icon ["text-[18px]" "text-primary-fixed"] "menu_book")
     [:span "Browse Lessons"]]]
   [:p {:class ["font-label-sm" "text-label-sm" "uppercase" "text-text-muted" "pt-1"]}
    footnote]])

(defn- map-card
  []
  [:div {:class ["bg-surface-container-low" "border" "border-border-gold/30" "rounded-xl"
                 "overflow-hidden" "shadow-xl" "flex" "flex-col"]}
   [:div {:class ["px-5" "py-3.5" "border-b" "border-border-subtle" "flex" "items-center"
                  "justify-between" "gap-3"]}
    [:div {:class ["flex" "items-center" "gap-2"]}
     (layout/icon ["text-[18px]" "text-primary-fixed"] "public")
     [:span {:class ["font-headline-sm" "text-headline-sm" "text-text-primary"]} "GALT map"]]
    [:span {:class ["px-2.5" "py-0.5" "rounded-full" "bg-primary-container" "border"
                    "border-border-gold/40" "font-label-sm" "text-label-sm" "uppercase"
                    "text-primary-fixed" "whitespace-nowrap"]}
     "Liberty Signals"]]
   [:div {:id "galt-globe"
          :class ["relative" "w-full" "h-72" "sm:h-80" "overflow-hidden"
                  "bg-surface-container-lowest" "flex" "items-center" "justify-center"]
          :data-effect "window.GaltMaps && window.GaltMaps.initGlobe(el)"}
    [:div {:data-globe-fallback true
           :class ["pointer-events-none" "absolute" "inset-0" "flex" "items-center"
                   "justify-center" "opacity-0" "transition-opacity" "duration-300"]}
     [:span {:class ["font-label-sm" "text-label-sm" "uppercase" "tracking-widest"
                     "text-text-muted"]}
      "Interactive 3D Atlas"]]]
   [:div {:class ["px-5" "py-3" "border-t" "border-border-subtle" "bg-surface-container"
                  "flex" "items-center" "justify-between" "gap-3"]}
    [:span {:class ["font-body-sm" "text-body-sm" "text-on-surface-variant"]}
     "Self-governed local circles"]
    [:span {:class ["font-label-sm" "text-label-sm" "uppercase" "text-primary-fixed"
                    "whitespace-nowrap"]}
     "Be the first in your area"]]])

(defn- hero
  []
  [:section {:class ["grid" "grid-cols-1" "lg:grid-cols-12" "gap-8" "lg:gap-12"
                     "items-center"]}
   (hero-copy)
   [:div {:class ["lg:col-span-5"]}
    (map-card)]])

(defn page
  [model]
  [:div {:id "landing-page"
         :class ["py-10" "sm:py-16"]
         :data-signals (charred/write-json-str (map-signals model))}
   (hero)
   [:div {:class ["hidden"] :data-effect "window.GaltMaps && window.GaltMaps.setPoints($mapPoints)"}]
   [:div {:class ["hidden"] :data-effect "window.GaltMaps && window.GaltMaps.setArcs($mapArcs)"}]])
