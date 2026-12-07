(ns galt.learn.adapters.presentation.learn
  (:require [clojure.string :as str]
            [galt.core.adapters.url-helpers :as url]
            [galt.core.views.new-layout :as layout]))

(def ^:private views
  {:lessons {:eyebrow "Individual Treatises" :title "All Lessons & Standalone Essays" :noun "Lesson" :empty-text "No lessons have been published yet."}
   :modules {:eyebrow "Module Catalog" :title "Core & Intermediate Modules" :noun "Module" :empty-text "No modules have been published yet."}
   :curricula {:eyebrow "Structured Paths" :title "Sovereign Curriculums" :noun "Curriculum" :empty-text "No curricula have been published yet."}})

(defn- learn-href
  [params]
  (url/add-query-params "/learn" params))

(defn- tab
  [{:keys [view count active?]}]
  [:a (cond-> {:href (learn-href {:view (name view)})
               :class (into ["relative" "flex" "items-center" "gap-1.5" "h-full" "font-label-sm" "text-[11px]" "sm:text-xs" "tracking-wider" "uppercase" "whitespace-nowrap"
                             "after:content-['']" "after:absolute" "after:bottom-0" "after:left-0" "after:right-0" "after:h-[2px]" "after:rounded-full"]
                            (if active?
                              ["font-semibold" "text-primary" "after:bg-primary" "after:shadow-[0_0_8px_#f5c242]"]
                              ["font-medium" "text-text-muted" "hover:text-text-primary" "transition-colors" "after:bg-transparent"]))}
        active? (assoc :aria-current "page"
                       :data-on:click__prevent "window.scrollTo({top: 0, behavior: 'smooth'})"))
   [:span (str/capitalize (name view))]
   [:span {:class (into ["px-1.5" "py-0.5" "rounded-full" "text-[10px]" "font-semibold"]
                        (if active?
                          ["bg-primary/15" "text-primary-fixed" "border" "border-border-gold/30"]
                          ["bg-surface-container" "text-text-muted"]))}
    count]])

(defn- pill
  [{:keys [view]} label topic active?]
  [:a {:href (learn-href (cond-> {:view (name view)} topic (assoc :topic topic)))
       :aria-current (when active? "true")
       :class (into ["px-3" "py-1" "rounded-full" "font-label-sm" "text-[11px]" "uppercase" "tracking-wider" "whitespace-nowrap" "transition-colors"]
                    (if active?
                      ["bg-primary" "text-on-primary" "font-semibold"]
                      ["bg-surface-container" "hover:bg-surface-container-high" "border" "border-border-gold/20" "text-on-surface-variant" "font-medium"]))}
   label])

(defn- sub-header
  [{:keys [tabs topics topic] :as catalog}]
  [:div {:class ["sticky" "top-16" "md:top-20" "z-40" "-mx-6" "lg:-mx-12" "bg-surface-container-lowest/90" "backdrop-blur-xl" "border-b" "border-border"]}
   [:div {:class ["px-6" "lg:px-12" "flex" "flex-col"]}
    [:nav {:aria-label "Library Navigation"
           :class ["flex" "items-center" "gap-3" "sm:gap-7" "h-12" "shrink-0" "overflow-x-auto" "no-scrollbar"]}
     (map tab tabs)]
    (when (seq topics)
      [:div {:class ["flex" "items-center" "gap-2" "pb-2"]}
       [:span {:class ["shrink-0" "font-label-sm" "text-label-sm" "tracking-wider" "uppercase" "text-text-muted"]}
        "Topic"]
       [:div {:role "group"
              :aria-label "Topic filter"
              :class ["flex" "items-center" "gap-1.5" "min-w-0" "overflow-x-auto" "no-scrollbar"]}
        (pill catalog "All" nil (nil? topic))
        (map (fn [name] (pill catalog name name (= name topic))) topics)]])]])

(defn- status-pill
  [text active?]
  [:button {:type "button"
            :class (into ["shrink-0" "flex" "items-center" "gap-1.5" "px-3" "py-1.5" "rounded-full" "cursor-pointer" "transition-colors"]
                         (if active?
                           ["bg-primary" "text-on-primary" "shadow-[0_0_12px_rgba(245,194,66,0.3)]"]
                           ["bg-surface-container" "text-on-surface" "border" "border-border-gold/40" "hover:bg-surface-container-highest" "hover:text-text-primary"]))}
   [:span {:class ["font-label-sm" "text-label-sm" "tracking-wider" "uppercase"]} text]])

(defn- status-filter
  []
  [:div {:class ["flex" "flex-wrap" "items-center" "gap-2"]}
   [:span {:class ["font-label-sm" "text-label-sm" "text-on-surface-variant"]} "Status"]
   (status-pill "All" true)
   (map #(status-pill % false) ["New" "In Progress" "Completed"])])

(def ^:private chip
  ["flex" "items-center" "gap-1.5" "px-2.5" "py-1" "rounded" "bg-surface-container" "border" "border-border-gold/20"])

(defn- hero
  []
  [:section {:class ["relative" "overflow-hidden" "rounded-xl" "bg-surface-container-low" "shadow-[0_4px_24px_rgba(0,0,0,0.6)]" "border" "border-border-gold/30" "p-5" "lg:p-6"]}
   [:div {:class ["absolute" "-top-16" "-right-16" "w-72" "h-72" "rounded-full" "bg-primary/10" "blur-3xl" "pointer-events-none"]}]
   [:div {:class ["relative" "z-10" "flex" "flex-col" "lg:max-w-2xl" "space-y-3.5"]}
    [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-2"]}
     [:div {:class ["flex" "items-center" "gap-2"]}
      [:span {:class ["w-2" "h-2" "rounded-full" "bg-primary" "shadow-[0_0_8px_#F5C242]"]}]
      [:span {:class ["font-label-sm" "text-label-sm" "uppercase" "tracking-widest" "text-primary" "font-semibold"]}
       "Scholar Progress"]]
     [:span {:class ["inline-flex" "items-center" "gap-1.5" "px-2.5" "py-0.5" "rounded-full" "bg-surface-container" "border" "border-border-gold/30"]}
      (layout/icon ["text-[13px]" "text-primary-fixed"] "military_tech")
      [:span {:class ["font-label-sm" "text-[11px]" "uppercase" "text-primary-fixed" "font-semibold" "tracking-wider"]}
       "Lvl 4 Sovereign Scholar"]]]
    [:div {:class ["flex" "flex-wrap" "items-baseline" "justify-between" "gap-3"]}
     [:div {:class ["flex" "items-baseline" "gap-2.5"]}
      [:span {:class ["font-headline-lg" "text-headline-lg" "leading-none" "text-text-primary" "tracking-tight" "font-semibold"]}
       "14 / 22"]
      [:span {:class ["font-label-sm" "text-label-sm" "text-primary-fixed" "tracking-wider" "uppercase" "font-semibold"]}
       "Modules Cleared"]]
     [:div {:class ["flex" "flex-wrap" "items-center" "gap-3"]}
      [:span {:class chip}
       (layout/icon ["text-[15px]" "text-primary-fixed"] "local_fire_department")
       [:span {:class ["font-label-sm" "text-[12px]" "text-text-primary" "font-semibold"]} "18d Streak"]]
      [:span {:class chip}
       (layout/icon ["text-[15px]" "text-primary"] "verified")
       [:span {:class ["font-label-sm" "text-[12px]" "text-text-primary" "font-semibold"]} "14/14 (100%)"]]]]
    [:div {:class ["flex" "flex-col" "space-y-1.5"]}
     [:div {:class ["w-full" "h-2" "rounded-full" "bg-surface-container-highest" "overflow-hidden" "border" "border-border-gold/20"]}
      [:div {:class ["h-full" "rounded-full" "bg-primary" "shadow-[0_0_10px_rgba(245,194,66,0.5)]" "transition-all" "duration-700" "ease-out"]
             :style "width: 68%;"}]]
     [:div {:class ["flex" "items-center" "justify-between" "font-label-sm" "text-[12px]" "text-text-muted"]}
      [:span "Overall Mastery: 68%"]
      [:span {:class ["text-primary-fixed" "font-medium"]} "Next: Austrian Praxeologist"]]]]])

(def ^:private card
  ["relative" "overflow-hidden" "rounded-xl" "bg-surface-container-low" "shadow-[0_4px_20px_rgba(0,0,0,0.5)]" "border" "border-border-gold/30"])

(def ^:private glass-pill
  ["px-2.5" "py-0.5" "rounded-full" "bg-surface-container-lowest/90" "backdrop-blur-md" "font-label-sm" "text-[11px]" "text-primary-fixed" "uppercase" "font-semibold" "border" "border-border-gold/30"])

(def ^:private primary-button
  ["w-full" "px-4" "py-2" "rounded-lg" "bg-primary" "text-on-primary" "font-label-sm" "text-xs" "font-semibold" "tracking-wider" "uppercase" "flex" "items-center" "justify-center" "gap-1.5" "shadow-[0_0_12px_rgba(245,194,66,0.25)]" "hover:bg-primary-fixed" "transition-all" "active:scale-[0.98]"])

(defn- ordinal-label
  [noun n]
  (format "%s %02d" noun n))

(defn- card-header
  [{:keys [thumbnail-url]} pills]
  [:div {:class (if thumbnail-url
                  ["relative" "w-full" "h-44" "overflow-hidden" "bg-surface-container-lowest"]
                  ["w-full"])}
   (when thumbnail-url
     [:img {:alt "" :class ["w-full" "h-full" "object-cover"] :src thumbnail-url}])
   (when thumbnail-url
     [:div {:class ["absolute" "inset-0" "bg-gradient-to-t" "from-surface-container-low" "via-surface-container-low/40" "to-transparent"]}])
   (into [:div {:class (if thumbnail-url
                         ["absolute" "top-3" "left-3" "right-3" "flex" "items-center" "justify-between" "gap-2"]
                         ["flex" "flex-wrap" "items-center" "gap-2" "pt-3" "px-3"])}]
         pills)])

(defn- progress-bar
  [height]
  [:div {:class ["w-full" height "rounded-full" "bg-surface-container-highest" "overflow-hidden"]}
   [:div {:class ["h-full" "rounded-full" "bg-primary"] :style "width: 0%;"}]])

(defn- lesson-card
  [{:keys [ordinal title summary slug topics] :as lesson}]
  [:article {:class (conj card "flex" "flex-col" "h-full" "justify-between")}
   (card-header lesson
                [[:span {:class glass-pill} (ordinal-label "Lesson" ordinal)]
                 [:span {:class glass-pill} "Unlocked"]])
   [:div {:class ["p-5" "flex" "flex-col" "space-y-4" "flex-1" "justify-between"]}
    [:div {:class ["space-y-1.5"]}
     (when (seq topics)
       [:div {:class ["font-label-sm" "text-label-sm" "text-text-muted" "normal-case" "capitalize"]}
        (str/join " • " topics)])
     [:h4 {:class ["font-headline-md" "text-headline-md" "text-text-primary" "leading-tight"]}
      title]
     [:p {:class ["font-body-md" "text-body-md" "text-on-surface-variant" "line-clamp-2"]}
      summary]]
    [:a {:href (str "/learn/" slug)
         :class ["w-full" "mt-2" "py-3" "px-4" "rounded-lg" "bg-surface-container-high" "hover:bg-surface-container-highest" "border" "border-border-gold/40" "text-text-primary" "font-label-md" "text-label-md" "font-semibold" "tracking-wider" "uppercase" "flex" "items-center" "justify-center" "gap-2" "transition-all" "active:scale-[0.98]"]}
     (layout/icon ["text-[18px]"] "play_arrow")
     [:span "Start Lesson"]]]])

(defn- module-card
  [{:keys [ordinal title topics lessons lesson-count] :as module}]
  [:article {:class card}
   (card-header module
                [[:span {:class glass-pill} (ordinal-label "Module" ordinal)]
                 [:span {:class glass-pill} (str "Unlocked • 0/" lesson-count)]])
   [:div {:class ["p-5" "flex" "flex-col" "space-y-4"]}
    [:div {:class ["space-y-1"]}
     (when (seq topics)
       [:div {:class ["font-label-sm" "text-[11px]" "text-text-muted" "uppercase" "tracking-wider"]}
        [:span {:class ["normal-case" "capitalize"]} (str/join " • " topics)]])
     [:h4 {:class ["font-headline-sm" "text-headline-sm" "text-text-primary" "leading-tight"]}
      title]]
    [:div {:class ["space-y-1.5"]}
     [:div {:class ["flex" "items-center" "justify-between" "font-label-sm" "text-[11px]" "text-text-muted"]}
      [:span "Module Progress"]
      [:span {:class ["text-primary-fixed" "font-semibold"]} "0%"]]
     (progress-bar "h-1.5")]
    (if (empty? lessons)
      [:p {:class ["font-body-sm" "text-body-sm" "text-on-surface-variant"]}
       "No published lessons yet."]
      [:div {:class ["space-y-4"]}
       [:ul {:class ["space-y-2" "pt-1" "border-t" "border-border-gold/20"]}
        (map (fn [{:keys [ordinal title slug]}]
               [:li {:class ["text-body-sm" "text-on-surface-variant"]}
                [:a {:href (str "/learn/" slug) :class ["hover:text-primary" "transition-colors"]}
                 (str ordinal ". " title)]])
             lessons)]
       [:a {:href (str "/learn/" (:slug (first lessons))) :class primary-button}
        [:span "Start Module"]
        (layout/icon ["text-[16px]"] "arrow_forward")]])]])

(defn- curriculum-card
  [{:keys [ordinal title summary lesson-count modules]}]
  [:article {:class ["rounded-xl" "bg-surface-container-low" "border" "border-border-gold/30" "shadow-[0_4px_20px_rgba(0,0,0,0.5)]" "p-5" "sm:p-6" "space-y-5"]}
   [:div {:class ["flex" "flex-col" "md:flex-row" "md:items-center" "justify-between" "gap-4"]}
    [:div {:class ["space-y-1.5"]}
     [:div {:class ["flex" "flex-wrap" "items-center" "gap-2"]}
      [:span {:class ["px-2.5" "py-0.5" "rounded-full" "bg-primary/15" "border" "border-border-gold/30" "font-label-sm" "text-[11px]" "text-primary-fixed" "uppercase" "font-semibold"]}
       (ordinal-label "Curriculum" ordinal)]
      [:span {:class ["font-label-sm" "text-[11px]" "text-secondary" "uppercase" "font-semibold"]}
       "Unlocked • 0%"]]
     [:h4 {:class ["font-headline-md" "text-headline-md" "text-text-primary" "leading-tight"]}
      title]
     [:p {:class ["font-body-md" "text-body-md" "text-on-surface-variant" "max-w-3xl"]}
      summary]]
    [:div {:class ["flex" "flex-col" "sm:items-end" "gap-2" "shrink-0"]}
     [:span {:class ["font-label-md" "text-label-md" "text-primary-fixed" "font-semibold"]}
      (str "0 / " lesson-count " LESSONS CLEARED")]
     [:div {:class ["w-full" "sm:w-48"]}
      (progress-bar "h-2")]]]
   (if (empty? modules)
     [:p {:class ["font-body-sm" "text-body-sm" "text-on-surface-variant"]}
      "No published modules yet."]
     [:div {:class ["grid" "grid-cols-1" "md:grid-cols-2" "gap-4" "pt-2" "border-t" "border-border-gold/20"]}
      (map (fn [{:keys [ordinal title lesson-count]}]
             [:div {:class ["p-4" "rounded-xl" "bg-surface-container" "border" "border-border-gold/20"]}
              [:span {:class ["font-label-sm" "text-[11px]" "text-text-muted" "uppercase" "block"]}
               (str (ordinal-label "Module" ordinal) " • " lesson-count " Lesson" (when (> lesson-count 1) "s"))]
              [:h5 {:class ["font-headline-sm" "text-headline-sm" "text-text-primary" "truncate"]}
               title]])
           modules)])])

(def ^:private cards
  {:lessons lesson-card
   :modules module-card
   :curricula curriculum-card})

(defn- view
  [{:keys [view items]}]
  (let [{:keys [eyebrow title noun empty-text]} (views view)]
    [:section {:class ["flex" "flex-col" "space-y-5"]}
     [:div {:class ["flex" "items-center" "justify-between"]}
      [:div
       [:span {:class ["font-label-sm" "text-label-sm" "uppercase" "tracking-widest" "text-primary-fixed" "font-semibold" "block"]}
        eyebrow]
       [:h3 {:class ["font-headline-lg" "text-headline-lg" "text-text-primary"]}
        title]]
      [:span {:class ["font-label-sm" "text-label-sm" "text-text-muted" "uppercase"]}
       (if (= 1 (count items))
         (str "1 " noun)
         (str (count items) " " noun "s"))]]
     (if (empty? items)
       [:p {:class ["font-body-md" "text-body-md" "text-on-surface-variant"]} empty-text]
       [:div {:class (into ["grid" "grid-cols-1"]
                           (if (= :curricula view) ["lg:grid-cols-2"] ["md:grid-cols-2" "lg:grid-cols-3"]))}
        (map (cards view) items)])]))

(defn present
  [catalog]
  {:page-title "Learn"
   :content [:div
             (sub-header catalog)
             [:div {:class ["max-w-7xl" "mx-auto" "flex" "flex-col" "space-y-8" "pt-6" "md:pt-8"]}
              (status-filter)
              (hero)
              (view catalog)]]})
