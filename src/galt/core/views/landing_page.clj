(ns galt.core.views.landing-page
  (:require
   [charred.api :as charred]
   [clojure.string :as str]
   [galt.core.views.landing-dialogs :as dialogs]
   [galt.core.views.landing-map :as landing-map]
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

(def ^:private discovery-map-copy
  {:eyebrow "Connect"
   :headline "Discover allies by place, group, or event"
   :paragraph "Locations stay strictly at city-level or pseudonymous precision—never exact street addresses. Once you find a local reading circle or meetup, move the conversation straight to Signal, Telegram, or Nostr."
   :cta "Be the first in your area"})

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

(def ^:private principles
  [{:icon "verified_user"
    :title "Optional Anonymity"
    :copy "Authenticate with Nostr, Lightning LNURL-auth, or a chosen alias—no email or KYC required."}
   {:icon "groups"
    :title "Self-Governed Groups"
    :copy "Local circles and study cohorts set their own rules, with no super-admin or central moderation."}
   {:icon "bolt"
    :title "Non-Custodial Bitcoin"
    :copy "Fund meetups, print runs, and local initiatives directly peer-to-peer with Bitcoin and Lightning."}
   {:icon "forum"
    :title "Existing Chat Tools"
    :copy "GALT handles discovery and curriculum—it never tries to replace Signal, Telegram, or Mastodon."}
   {:icon "code"
    :title "Open Source"
    :copy "Transparent software, open governance primitives, and a public curriculum published on GitHub."}
   {:icon "hub"
    :title "Decentralization Path"
    :copy "Architected from day one to evolve onto open Bitcoin and Nostr relay protocols."}])

(defn- section-heading
  [eyebrow headline]
  [:div {:class ["flex" "flex-col" "gap-2" "max-w-2xl"]}
   [:span {:class ["font-label-sm" "text-label-sm" "uppercase" "text-primary-fixed"]}
    eyebrow]
   [:h2 {:class ["font-headline-lg" "text-headline-lg" "text-text-primary" "text-balance"]}
    headline]])

(defn- principle-card
  [{:keys [icon title copy]}]
  [:article {:class ["h-full" "bg-surface-container-low" "border" "border-border-gold/30"
                     "rounded-xl" "p-6" "flex" "flex-col" "gap-3"]}
   [:div {:class ["w-10" "h-10" "rounded-lg" "bg-primary-container" "border"
                  "border-border-gold/40" "flex" "items-center" "justify-center"
                  "text-primary-fixed"]}
    (layout/icon ["text-xl"] icon)]
   [:h3 {:class ["font-headline-sm" "text-headline-sm" "text-text-primary"]}
    title]
   [:p {:class ["font-body-sm" "text-body-sm" "text-on-surface-variant" "text-pretty"]}
    copy]])

(defn- principles-section
  []
  [:section {:id "principles" :class ["flex" "flex-col" "gap-8"]}
   (section-heading "Architecture & Ethos"
                    "Core Principles — High-signal coordination, zero custody")
   [:div {:class ["grid" "grid-cols-1" "md:grid-cols-2" "lg:grid-cols-3" "gap-6"
                  "items-stretch"]}
    (map principle-card principles)]])

(def ^:private how-it-works
  [{:step "01 • Join"
    :title "Optionally Anonymous"
    :copy "Sign in with a Lightning wallet or Nostr key in seconds, or browse openly."}
   {:step "02 • Discover"
    :title "People, Groups, Lessons"
    :copy "Explore nearby circles, upcoming salons, and open treatises at your own pace."}
   {:step "03 • Connect"
    :title "Organize Locally"
    :copy "Meet allies in your city and continue coordination in Signal, Telegram, or Nostr."}
   {:step "04 • Fund"
    :title "Bitcoin & Lightning"
    :copy "Support speakers, venues, and local projects directly without intermediaries."}])

(defn- step-card
  [{:keys [step title copy]}]
  [:article {:class ["h-full" "bg-surface-container-low" "border" "border-border-gold/30"
                     "rounded-xl" "p-6" "flex" "flex-col" "gap-2.5"]}
   [:span {:class ["font-label-sm" "text-label-sm" "uppercase" "text-primary-fixed"]}
    step]
   [:h3 {:class ["font-headline-sm" "text-headline-sm" "text-text-primary"]}
    title]
   [:p {:class ["font-body-sm" "text-body-sm" "text-on-surface-variant" "text-pretty"]}
    copy]])

(defn- how-it-works-section
  []
  [:section {:id "how-it-works" :class ["flex" "flex-col" "gap-8"]}
   (section-heading "Workflow" "How It Works")
   [:div {:class ["grid" "grid-cols-1" "sm:grid-cols-2" "lg:grid-cols-4" "gap-6"
                  "items-stretch"]}
    (map step-card how-it-works)]])

(def ^:private primary-cta-classes
  ["inline-flex" "items-center" "justify-center" "gap-2" "px-6" "py-3.5"
   "bg-primary" "hover:bg-primary-fixed" "text-on-primary" "font-label-md" "text-label-md"
   "uppercase" "rounded-lg" "transition-colors" "duration-300" "cursor-pointer"
   "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])

(def ^:private secondary-cta-classes
  ["inline-flex" "items-center" "justify-center" "gap-2" "px-5" "py-3"
   "bg-surface-container-high" "hover:bg-surface-container-highest" "border"
   "border-border-gold/30" "text-text-primary" "font-label-md" "text-label-md"
   "uppercase" "rounded-lg" "transition-colors" "duration-300" "cursor-pointer"
   "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])

(defn- founding-phase-section
  [signed-in?]
  [:section {:id "founding-phase"
             :class ["bg-surface-container-low" "border" "border-border-gold/40"
                     "rounded-xl" "p-6" "sm:p-10" "shadow-xl" "flex" "flex-col" "gap-6"
                     "text-center" "items-center"]}
   [:div {:class ["flex" "flex-col" "items-center" "gap-2" "max-w-2xl"]}
    [:span {:class ["px-3" "py-1" "rounded-full" "bg-primary-container" "border"
                    "border-border-gold/40" "font-label-sm" "text-label-sm" "uppercase"
                    "text-primary-fixed"]}
     "Founding Phase"]
    [:h2 {:class ["font-headline-lg" "text-headline-lg" "text-text-primary" "text-balance"]}
     "Founding Phase — Help shape the network and curriculum"]
    [:p {:class ["font-body-md" "text-body-md" "text-on-surface-variant" "text-pretty"]}
     "Be the first in your area to seed a local circle, host a study salon, or contribute to the open library."]]
   [:div {:class ["w-full" "max-w-xl" "flex" "flex-col" "gap-3" "pt-2"]}
    (when-not signed-in?
      [:button {:type "button"
                :id "join-early-member-cta"
                :data-on:click (dialogs/open-dialog dialogs/join-dialog-id)
                :class primary-cta-classes}
       (layout/icon ["text-lg"] "bolt")
       [:span "Join as an early member"]])
    [:div {:class ["grid" "grid-cols-1" "sm:grid-cols-2" "gap-3"]}
     (if signed-in?
       [:a {:href "/groups/new" :id "start-group-cta" :class secondary-cta-classes}
        [:span "Start a Group"]]
       [:button {:type "button"
                 :id "start-group-cta"
                 :data-on:click (dialogs/open-dialog dialogs/start-group-dialog-id)
                 :class secondary-cta-classes}
        [:span "Start a Group"]])
     [:button {:type "button"
               :id "propose-topic-cta"
               :data-on:click (dialogs/open-dialog (if signed-in?
                                                     dialogs/suggestion-dialog-id
                                                     dialogs/propose-dialog-id))
               :class secondary-cta-classes}
      [:span "Propose a Lesson Topic"]]]]])

(defn- discovery-map-legend
  []
  [:div {:id "discovery-map-legend"
         :class ["flex" "flex-wrap" "items-center" "gap-4"]}
   [:div {:class ["flex" "items-center" "gap-1.5"]}
    [:span {:aria-hidden "true"
            :class ["inline-block" "h-2.5" "w-2.5" "rounded-full" "bg-primary"]}]
    [:span {:class ["font-label-sm" "text-label-sm" "uppercase" "text-on-surface-variant"]}
     "Founding Members"]]
   [:span {:class ["inline-flex" "items-center" "px-2" "py-0.5" "rounded-full" "bg-secondary"
                   "text-on-secondary" "font-label-sm" "text-label-sm" "uppercase"]}
    "Events"]])

(defn- discovery-map-card
  [model]
  [:div {:class ["bg-surface-container-low" "border" "border-border-gold/30" "rounded-xl"
                 "overflow-hidden" "shadow-xl" "flex" "flex-col"]}
   [:div {:class ["px-5" "py-3.5" "border-b" "border-border-subtle" "flex" "flex-wrap"
                  "items-center" "justify-between" "gap-3"]}
    [:span {:class ["font-headline-sm" "text-headline-sm" "text-text-primary"]}
     "Discovery Map Preview"]
    (when (seq (:events model))
      (discovery-map-legend))]
   [:div {:id "galt-flat-map"
          :class ["relative" "w-full" "aspect-video" "overflow-hidden" "bg-canvas-base"]
          :data-effect "window.GaltMaps && window.GaltMaps.initFlat(el)"}
    [:svg {:viewBox "0 -11.25 360 202.5"
           :preserveAspectRatio "xMidYMid meet"
           :role "img"
           :aria-label "World map of GALT cities and Events"
           :class ["absolute" "inset-0" "h-full" "w-full" "text-outline"]}
     [:path {:d landing-map/land-path
             :fill "currentColor"
             :fill-opacity "0.18"
             :fill-rule "evenodd"
             :stroke "currentColor"
             :stroke-opacity "0.6"
             :stroke-width "0.4"
             :stroke-linejoin "round"}]]]])

(defn- discovery-map-copy-column
  [signed-in?]
  [:div {:class ["lg:col-span-5" "flex" "flex-col" "gap-5"]}
   [:span {:class ["font-label-sm" "text-label-sm" "uppercase" "text-primary-fixed"]}
    (:eyebrow discovery-map-copy)]
   [:h2 {:class ["font-headline-lg" "text-headline-lg" "text-text-primary" "text-balance"]}
    (:headline discovery-map-copy)]
   [:p {:class ["font-body-md" "text-body-md" "text-on-surface-variant" "text-pretty"]}
    (:paragraph discovery-map-copy)]
   (when-not signed-in?
     [:div {:class ["pt-1"]}
      [:button {:type "button"
                :id "be-first-cta"
                :data-on:click (dialogs/open-dialog dialogs/be-first-dialog-id)
                :class ["inline-flex" "items-center" "gap-2" "px-5" "py-2.5"
                        "bg-surface-container-high" "hover:bg-surface-container-highest" "border"
                        "border-border-gold/30" "text-text-primary" "font-label-md" "text-label-md"
                        "uppercase" "rounded-lg" "transition-colors" "duration-300" "cursor-pointer"
                        "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"]}
       [:span (:cta discovery-map-copy)]
       (layout/icon ["text-lg" "text-primary-fixed"] "arrow_forward")]])])

(defn- discovery-map-section
  [model signed-in?]
  [:section {:id "connect-preview"
             :class ["scroll-mt-24" "grid" "grid-cols-1" "lg:grid-cols-12" "gap-8" "lg:gap-12"
                     "items-center"]}
   [:div {:class ["lg:col-span-7"]}
    (discovery-map-card model)]
   (discovery-map-copy-column signed-in?)])

(def ^:private learn-copy
  {:eyebrow "Learn • Growing Open Library"
   :headline "Valuable on your own, richer with a group"
   :paragraph "Self-paced treatises on sound money, Austrian economics, and sovereign tooling—designed for solo study or local salon discussion."})

(def ^:private carousel-track-id "learn-carousel-track")

(def ^:private carousel-arrow-classes
  ["w-10" "h-10" "rounded-lg" "bg-surface-container-high" "hover:bg-surface-container-highest"
   "border" "border-border-gold/30" "text-text-primary" "flex" "items-center"
   "justify-center" "cursor-pointer" "transition-colors" "duration-300"
   "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])

(def ^:private carousel-edge-classes
  ["absolute" "top-1/2" "-translate-y-1/2" "z-20" "w-10" "h-10" "rounded-full"
   "bg-canvas-base/90" "border" "border-border-gold/50" "text-primary-fixed" "shadow-lg"
   "flex" "items-center" "justify-center" "cursor-pointer" "backdrop-blur-md"
   "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])

(defn- carousel-script
  []
  (str "const track = document.getElementById('" carousel-track-id "');"
       "if (!track) return;"
       "const cards = Array.from(track.querySelectorAll('[data-carousel-card]'));"
       "if (!cards.length) return;"
       "const step = cards.length > 1"
       " ? cards[1].offsetLeft - cards[0].offsetLeft : cards[0].offsetWidth;"
       "const max = Math.max(0, track.scrollWidth - track.clientWidth);"
       "const last = Math.max(0, Math.round(max / (step || 1)));"))

(def ^:private sync-carousel-expression
  (str (carousel-script)
       "const index = Math.max(0, Math.min(last,"
       " Math.round(track.scrollLeft / (step || 1))));"
       "$learnAtStart = track.scrollLeft <= 8;"
       "$learnAtEnd = max <= 8 || track.scrollLeft >= max - 8;"
       "$learnPages = last + 1;"
       "$learnIndex = index;"))

(defn- move-carousel-expression
  [direction]
  (str (carousel-script)
       "const index = Math.max(0, Math.min(last,"
       " Math.round(track.scrollLeft / (step || 1))));"
       "const target = cards[Math.max(0, Math.min(last, index + " direction "))];"
       "if (!target) return;"
       "track.scrollTo({left: target.offsetLeft - cards[0].offsetLeft,"
       " behavior: 'smooth'});"))

(defn- go-to-card-expression
  [index]
  (str (carousel-script)
       "const target = cards[" index "];"
       "if (!target) return;"
       "track.scrollTo({left: target.offsetLeft - cards[0].offsetLeft,"
       " behavior: 'smooth'});"))

(defn- learn-card
  [{:keys [title slug summary topics thumbnail-url]}]
  [:a {:href (str "/learn/" slug)
       :data-carousel-card "true"
       :aria-label (str "Read " title)
       :class ["group" "snap-start" "shrink-0" "w-full" "lg:w-[calc((100%-48px)/3)]"
               "bg-surface-container-low" "border" "border-border-gold/30" "rounded-xl"
               "overflow-hidden" "flex" "flex-col" "transition-colors" "duration-300"
               "hover:border-primary/40" "focus-visible:outline-none" "focus-visible:ring-2"
               "focus-visible:ring-primary"]}
   (if thumbnail-url
     [:div {:class ["aspect-video" "w-full" "overflow-hidden" "bg-surface-container-lowest"]}
      [:img {:src thumbnail-url
             :alt ""
             :class ["w-full" "h-full" "object-cover"]}]]
     [:div {:data-lesson-placeholder "true"
            :class ["aspect-video" "w-full" "flex" "items-center" "justify-center"
                    "bg-primary-container" "border-b" "border-border-gold/20"]}
      (layout/icon ["text-4xl" "text-primary-fixed"] "menu_book")])
   [:div {:class ["p-5" "flex-1" "flex" "flex-col" "justify-between" "gap-4"]}
    [:div {:class ["flex" "flex-col" "gap-1.5"]}
     (when (seq topics)
       [:span {:data-topic-label "true"
               :class ["font-label-sm" "text-label-sm" "uppercase" "tracking-wider"
                       "text-primary-fixed"]}
        (str/join " • " (take 2 topics))])
     [:h3 {:class ["font-headline-sm" "text-headline-sm" "text-text-primary"
                   "group-hover:text-primary-fixed" "transition-colors"]}
      title]
     [:p {:class ["font-body-sm" "text-body-sm" "text-on-surface-variant" "text-pretty"
                  "line-clamp-3"]}
      summary]]
    [:span {:class ["inline-flex" "items-center" "gap-1.5" "font-label-sm"
                    "text-label-sm" "uppercase" "text-primary-fixed"]}
     [:span "Read Lesson"]
     (layout/icon ["text-base"] "arrow_forward")]]])

(defn- carousel-dot
  [index]
  [:button {:type "button"
            :aria-label (str "Go to lesson " (inc index))
            :aria-current (when (zero? index) "true")
            :data-show (str "$learnPages > " index)
            :data-attr:aria-current (str "$learnIndex === " index " ? 'true' : 'false'")
            :data-on:click (go-to-card-expression index)
            :class ["h-2" "w-2" "rounded-full" "bg-surface-container-highest"
                    "transition-all" "duration-300" "cursor-pointer"
                    "aria-[current=true]:w-6" "aria-[current=true]:bg-primary"]}])

(defn- carousel-dots
  [lessons]
  [:div {:role "tablist"
         :aria-label "Lesson carousel pagination"
         :class ["flex" "items-center" "justify-center" "gap-2"]}
   (map-indexed (fn [index _] (carousel-dot index)) lessons)])

(defn- learn-carousel-section
  [lessons]
  (when (seq lessons)
    [:section {:id "learn-carousel" :class ["flex" "flex-col" "gap-6"]}
     [:div {:class ["flex" "flex-col" "sm:flex-row" "sm:items-end" "justify-between"
                    "gap-4"]}
      [:div {:class ["flex" "flex-col" "gap-2" "max-w-2xl"]}
       [:span {:class ["font-label-sm" "text-label-sm" "uppercase" "text-primary-fixed"]}
        (:eyebrow learn-copy)]
       [:h2 {:class ["font-headline-lg" "text-headline-lg" "text-text-primary" "text-balance"]}
        (:headline learn-copy)]
       [:p {:class ["font-body-md" "text-body-md" "text-on-surface-variant" "text-pretty"]}
        (:paragraph learn-copy)]]
      (when (> (count lessons) 1)
        [:div {:class ["flex" "items-center" "gap-2" "shrink-0" "self-start" "sm:self-end"]}
         [:button {:type "button" :aria-label "Previous lesson"
                   :class carousel-arrow-classes
                   :data-on:click (move-carousel-expression "-1")}
          (layout/icon ["text-xl"] "arrow_back")]
         [:button {:type "button" :aria-label "Next lesson"
                   :class carousel-arrow-classes
                   :data-on:click (move-carousel-expression "1")}
          (layout/icon ["text-xl"] "arrow_forward")]])]
     (when (> (count lessons) 1)
       (carousel-dots lessons))
     [:div {:class ["relative"]}
      [:div {:id carousel-track-id
             :class ["flex" "gap-6" "overflow-x-auto" "no-scrollbar" "snap-x"
                     "snap-mandatory" "scroll-smooth" "pb-2"]
             :data-effect sync-carousel-expression
             :data-on:scroll sync-carousel-expression
             :data-on:resize__window sync-carousel-expression}
       (map learn-card lessons)]
      (when (> (count lessons) 1)
        (list
         [:button {:type "button" :aria-label "Scroll left"
                   :style "display: none"
                   :class (conj carousel-edge-classes "left-2")
                   :data-show "!$learnAtStart"
                   :data-on:click (move-carousel-expression "-1")}
          (layout/icon ["text-xl"] "chevron_left")]
         [:button {:type "button" :aria-label "Scroll right"
                   :style "display: none"
                   :class (conj carousel-edge-classes "right-2")
                   :data-show "!$learnAtEnd"
                   :data-on:click (move-carousel-expression "1")}
          (layout/icon ["text-xl"] "chevron_right")]))]]))

(defn- map-signals
  [model]
  {:mapPoints (points model)
   :mapArcs (:arcs model)
   :learnIndex 0
   :learnPages (max 1 (count (:lessons model)))
   :learnAtStart true
   :learnAtEnd false})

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
  [:section {:id "hero"
             :class ["grid" "grid-cols-1" "lg:grid-cols-12" "gap-8" "lg:gap-12"
                     "items-center"]}
   (hero-copy)
   [:div {:class ["lg:col-span-5"]}
    (map-card)]])

(defn page
  [model]
  (let [signed-in? (:signed-in? model)]
    [:div {:id "landing-page"
           :class ["py-10" "sm:py-16" "flex" "flex-col" "gap-16" "sm:gap-24"]
           :data-signals (charred/write-json-str (map-signals model))
           :data-signals:dialog "''"}
     (hero)
     (principles-section)
     (discovery-map-section model signed-in?)
     (learn-carousel-section (:lessons model))
     (how-it-works-section)
     (founding-phase-section signed-in?)
     (dialogs/dialogs signed-in?)
     [:div {:class ["hidden"] :data-effect "window.GaltMaps && window.GaltMaps.setPoints($mapPoints)"}]
     [:div {:class ["hidden"] :data-effect "window.GaltMaps && window.GaltMaps.setArcs($mapArcs)"}]]))
