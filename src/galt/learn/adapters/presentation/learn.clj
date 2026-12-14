(ns galt.learn.adapters.presentation.learn
  (:require [charred.api :as charred]
            [clojure.string :as str]
            [galt.core.adapters.url-helpers :as url]
            [galt.core.views.landing-buttons :as buttons]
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
               :class (into ["relative" "flex" "items-center" "gap-1.5" "h-full" "font-label" "text-[11px]" "sm:text-xs" "tracking-wider" "uppercase" "whitespace-nowrap"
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

(def ^:private pill-base
  ["shrink-0" "flex" "items-center" "gap-1.5" "whitespace-nowrap" "px-3" "py-1.5" "rounded-full" "cursor-pointer" "transition-colors"])

(def ^:private pill-label
  ["font-label" "text-label-sm" "tracking-wider" "uppercase"])

(def ^:private filter-row-classes
  ["flex" "flex-wrap" "items-center" "gap-2"])

(def ^:private filter-label-classes
  ["font-label" "text-label-sm" "text-on-surface-variant"])

(defn- pill-classes
  [active?]
  (into pill-base
        (if active?
          ["bg-primary" "text-on-primary" "shadow-[0_0_12px_rgba(245,194,66,0.3)]"]
          ["bg-surface-container" "text-on-surface" "border" "border-border-gold/40" "hover:bg-surface-container-highest" "hover:text-text-primary"])))

(defn- pill
  [{:keys [view]} topic active?]
  [:a {:href (learn-href (cond-> {:view (name view)} topic (assoc :topic topic)))
       :aria-current (when active? "true")
       :class (pill-classes active?)}
   [:span {:class pill-label} (or topic "All")]])

(defn- sub-header
  [{:keys [tabs]}]
  [:div {:class ["sticky" "top-16" "md:top-20" "z-40" "-mx-6" "lg:-mx-12" "bg-surface-container-lowest/90" "backdrop-blur-xl" "border-b" "border-border"]}
   [:div {:class ["px-6" "lg:px-12"]}
    [:nav {:aria-label "Library Navigation"
           :class ["flex" "items-center" "gap-3" "sm:gap-7" "h-12" "shrink-0" "overflow-x-auto" "no-scrollbar"]}
     (map tab tabs)]]])

(defn- status-pill
  [text active?]
  [:button {:type "button"
            :class (pill-classes active?)}
   [:span {:class pill-label} text]])

(defn- filter-row
  [label content]
  (into [:div {:class filter-row-classes}
         [:span {:class filter-label-classes} label]]
        content))

(defn- filters
  [{:keys [topics topic] :as catalog}]
  [:div {:class ["flex" "flex-col" "gap-3"]}
   (when (seq topics)
     (filter-row "Topic"
                 [(into [:div {:role "group"
                               :aria-label "Topic filter"
                               :class (into filter-row-classes ["min-w-0"])}
                         (pill catalog nil (nil? topic))]
                        (map #(pill catalog % (= % topic)) topics))]))
   (filter-row "Status"
               (into [(status-pill "All" true)]
                     (map #(status-pill % false) ["New" "In Progress" "Completed"])))])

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
      [:span {:class ["font-label" "text-label-sm" "uppercase" "tracking-widest" "text-primary" "font-semibold"]}
       "Scholar Progress"]]
     [:span {:class ["inline-flex" "items-center" "gap-1.5" "px-2.5" "py-0.5" "rounded-full" "bg-surface-container" "border" "border-border-gold/30"]}
      (layout/icon ["text-[13px]" "text-primary-fixed"] "military_tech")
      [:span {:class ["font-label" "text-[11px]" "uppercase" "text-primary-fixed" "font-semibold" "tracking-wider"]}
       "Lvl 4 Sovereign Scholar"]]]
    [:div {:class ["flex" "flex-wrap" "items-baseline" "justify-between" "gap-3"]}
     [:div {:class ["flex" "items-baseline" "gap-2.5"]}
      [:span {:class ["font-headline" "text-headline-lg" "leading-none" "text-text-primary" "tracking-tight" "font-semibold"]}
       "14 / 22"]
      [:span {:class ["font-label" "text-label-sm" "text-primary-fixed" "tracking-wider" "uppercase" "font-semibold"]}
       "Modules Cleared"]]
     [:div {:class ["flex" "flex-wrap" "items-center" "gap-3"]}
      [:span {:class chip}
       (layout/icon ["text-[15px]" "text-primary-fixed"] "local_fire_department")
       [:span {:class ["font-label" "text-[12px]" "text-text-primary" "font-semibold"]} "18d Streak"]]
      [:span {:class chip}
       (layout/icon ["text-[15px]" "text-primary"] "verified")
       [:span {:class ["font-label" "text-[12px]" "text-text-primary" "font-semibold"]} "14/14 (100%)"]]]]
    [:div {:class ["flex" "flex-col" "space-y-1.5"]}
     [:div {:class ["w-full" "h-2" "rounded-full" "bg-surface-container-highest" "overflow-hidden" "border" "border-border-gold/20"]}
      [:div {:class ["h-full" "rounded-full" "bg-primary" "shadow-[0_0_10px_rgba(245,194,66,0.5)]" "transition-all" "duration-700" "ease-out"]
             :style "width: 68%;"}]]
     [:div {:class ["flex" "items-center" "justify-between" "font-label" "text-[12px]" "text-text-muted"]}
      [:span "Overall Mastery: 68%"]
      [:span {:class ["text-primary-fixed" "font-medium"]} "Next: Austrian Praxeologist"]]]]])

(def ^:private card
  ["relative" "overflow-hidden" "rounded-xl" "bg-surface-container-low" "shadow-[0_4px_20px_rgba(0,0,0,0.5)]" "border" "border-border-gold/30"])

(def ^:private glass-pill
  ["px-2.5" "py-0.5" "rounded-full" "bg-surface-container-lowest/90" "backdrop-blur-md" "font-label" "text-[11px]" "text-primary-fixed" "uppercase" "font-semibold" "border" "border-border-gold/30"])

(def ^:private primary-button
  ["w-full" "px-4" "py-2" "rounded-lg" "bg-primary" "text-on-primary" "font-label" "text-xs" "font-semibold" "tracking-wider" "uppercase" "flex" "items-center" "justify-center" "gap-1.5" "shadow-[0_0_12px_rgba(245,194,66,0.25)]" "hover:text-on-primary-fixed" "hover:bg-primary-fixed" "transition-all" "active:scale-[0.98]"])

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

(defn- lesson-status-pill
  [{:keys [locked? is-free progress-status]}]
  (cond
    locked?
    [:span {:class (conj glass-pill "inline-flex" "items-center" "gap-1" "text-text-muted")}
     (layout/icon ["text-[13px]"] "lock")
     [:span "Locked"]]

    (= :completed progress-status)
    [:span {:class ["inline-flex" "items-center" "gap-1" "px-2.5" "py-0.5" "rounded-full"
                    "bg-surface-container-lowest/90" "backdrop-blur-md" "font-label"
                    "text-[11px]" "text-status-success" "uppercase" "font-semibold"
                    "border" "border-status-success/40"]}
     (layout/icon ["text-[13px]"] "check_circle")
     [:span "Completed"]]

    (= :in-progress progress-status)
    [:span {:class (conj glass-pill "inline-flex" "items-center" "gap-1")}
     (layout/icon ["text-[13px]"] "schedule")
     [:span "In Progress"]]

    (and (nil? progress-status) is-free)
    [:span {:class glass-pill} "Free"]

    :else
    [:span {:class glass-pill} (if is-free "Free" "New")]))

(def ^:private secondary-lesson-button
  ["w-full" "mt-2" "py-3" "px-4" "rounded-lg" "bg-surface-container-high" "hover:bg-surface-container-highest"
   "border" "border-border-gold/40" "text-text-primary" "font-label" "text-label-md" "font-semibold"
   "tracking-wider" "uppercase" "flex" "items-center" "justify-center" "gap-2" "transition-all" "active:scale-[0.98]"])

(def ^:private locked-lesson-button
  ["w-full" "mt-2" "py-3" "px-4" "rounded-lg" "bg-surface-container" "hover:bg-surface-container-high"
   "border" "border-border-gold/20" "text-text-muted" "hover:text-text-primary" "font-label" "text-label-md"
   "font-semibold" "tracking-wider" "uppercase" "flex" "items-center" "justify-center" "gap-2"
   "transition-all" "cursor-pointer" "active:scale-[0.98]"])

(defn- lesson-action
  [{:keys [slug locked? progress-status]}]
  (cond
    locked?
    [:button {:type "button"
              :data-on:click (str "$loginReturnTo = '/learn/" slug "'; $learnLoginDialog = true")
              :class locked-lesson-button}
     (layout/icon ["text-[18px]"] "lock")
     [:span "Log in to unlock"]]

    (= :completed progress-status)
    [:a {:href (str "/learn/" slug)
         :class secondary-lesson-button}
     (layout/icon ["text-[18px]"] "replay")
     [:span "Review Lesson"]]

    (= :in-progress progress-status)
    [:a {:href (str "/learn/" slug)
         :class (into ["mt-2" "py-3"] (remove #{"py-2"} primary-button))}
     (layout/icon ["text-[18px]"] "play_arrow")
     [:span "Resume Lesson"]]

    :else
    [:a {:href (str "/learn/" slug)
         :class secondary-lesson-button}
     (layout/icon ["text-[18px]"] "play_arrow")
     [:span "Start Lesson"]]))

(defn- lesson-card
  [{:keys [ordinal title summary topics read-minutes has-video? has-quiz? locked? is-free progress-status] :as lesson}
   logged-in?]
  [:article {:class (conj card "flex" "flex-col" "h-full" "justify-between")}
   (card-header lesson
                [[:span {:class glass-pill} (ordinal-label "Lesson" ordinal)]
                 (lesson-status-pill {:locked? locked?
                                      :is-free (and (not logged-in?) is-free)
                                      :progress-status (when logged-in? progress-status)})])
   [:div {:class ["p-5" "flex" "flex-col" "space-y-4" "flex-1" "justify-between"]}
    [:div {:class ["space-y-2"]}
     (when (seq topics)
       [:div {:class ["font-label" "text-label-sm" "text-text-muted" "normal-case" "capitalize"]}
        (str/join " • " topics)])
     [:h4 {:class ["font-headline" "text-headline-md" "text-text-primary" "leading-tight"]}
      title]
     [:p {:class ["font-body" "text-body-md" "text-on-surface-variant" "line-clamp-2"]}
      summary]
     [:div {:class ["flex" "flex-wrap" "items-center" "gap-3" "pt-1" "font-label" "text-label-sm" "text-text-muted"]}
      [:span {:class ["inline-flex" "items-center" "gap-1"]}
       (layout/icon ["text-[15px]" "text-primary-fixed"] "schedule")
       [:span (str "~" (or read-minutes 1) " min")]]
      (when has-video?
        [:span {:class ["inline-flex" "items-center" "gap-1"]}
         (layout/icon ["text-[15px]" "text-primary-fixed"] "play_circle")
         [:span "Video"]])
      (when has-quiz?
        [:span {:class ["inline-flex" "items-center" "gap-1"]}
         (layout/icon ["text-[15px]" "text-primary-fixed"] "quiz")
         [:span "Quiz"]])]]
    (lesson-action lesson)]])

(defn- module-card
  [{:keys [ordinal title summary topics lessons lesson-count] :as module} _logged-in?]
  [:article {:class (conj card "flex" "flex-col" "h-full" "justify-between")}
   (card-header module
                [[:span {:class glass-pill} (ordinal-label "Module" ordinal)]
                 [:span {:class glass-pill} (str "Unlocked • 0/" lesson-count)]])
   [:div {:class ["p-5" "flex" "flex-col" "space-y-4" "flex-1" "justify-between"]}
    [:div {:class ["space-y-4"]}
     [:div {:class ["space-y-1.5"]}
      (when (seq topics)
        [:div {:class ["font-label" "text-[11px]" "text-text-muted" "uppercase" "tracking-wider"]}
         [:span {:class ["normal-case" "capitalize"]} (str/join " • " topics)]])
      [:h4 {:class ["font-headline" "text-headline-sm" "text-text-primary" "leading-tight"]}
       title]
      (when-not (str/blank? summary)
        [:p {:class ["font-body" "text-body-sm" "text-on-surface-variant" "line-clamp-2"]}
         summary])]
     [:div {:class ["space-y-1.5"]}
      [:div {:class ["flex" "items-center" "justify-between" "font-label" "text-[11px]" "text-text-muted"]}
       [:span "Module Progress"]
       [:span {:class ["text-primary-fixed" "font-semibold"]} "0%"]]
      (progress-bar "h-1.5")]]
    (if (empty? lessons)
      [:p {:class ["font-body" "text-body-sm" "text-on-surface-variant"]}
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
  [{:keys [ordinal title summary topics lesson-count modules] :as curriculum} _logged-in?]
  (let [first-lesson (some (comp first :lessons) modules)]
    [:article {:class (conj card "flex" "flex-col" "h-full" "justify-between")}
     (card-header curriculum
                  [[:span {:class glass-pill} (ordinal-label "Curriculum" ordinal)]
                   [:span {:class glass-pill} (str "Unlocked • 0/" lesson-count)]])
     [:div {:class ["p-5" "flex" "flex-col" "space-y-4" "flex-1" "justify-between"]}
      [:div {:class ["space-y-4"]}
       [:div {:class ["space-y-1.5"]}
        (when (seq topics)
          [:div {:class ["font-label" "text-[11px]" "text-text-muted" "uppercase" "tracking-wider"]}
           [:span {:class ["normal-case" "capitalize"]} (str/join " • " topics)]])
        [:h4 {:class ["font-headline" "text-headline-sm" "text-text-primary" "leading-tight"]}
         title]
        (when-not (str/blank? summary)
          [:p {:class ["font-body" "text-body-sm" "text-on-surface-variant" "line-clamp-2"]}
           summary])]
       [:div {:class ["space-y-1.5"]}
        [:div {:class ["flex" "items-center" "justify-between" "font-label" "text-[11px]" "text-text-muted"]}
         [:span "Curriculum Progress"]
         [:span {:class ["text-primary-fixed" "font-semibold"]} "0%"]]
        (progress-bar "h-1.5")]]
      (if (empty? modules)
        [:p {:class ["font-body" "text-body-sm" "text-on-surface-variant"]}
         "No published modules yet."]
        [:div {:class ["space-y-4"]}
         [:ul {:class ["space-y-2" "pt-1" "border-t" "border-border-gold/20"]}
          (map (fn [{:keys [ordinal title lesson-count]}]
                 [:li {:class ["flex" "items-center" "justify-between" "gap-2" "text-body-sm" "text-on-surface-variant"]}
                  [:span {:class ["truncate"]} (str ordinal ". " title)]
                  [:span {:class ["shrink-0" "font-label" "text-[11px]" "text-text-muted"]}
                   (str lesson-count " Lesson" (when (not= 1 lesson-count) "s"))]])
               modules)]
         (when first-lesson
           [:a {:href (str "/learn/" (:slug first-lesson)) :class primary-button}
            [:span "Start Curriculum"]
            (layout/icon ["text-[16px]"] "arrow_forward")])])]]))

(def ^:private cards
  {:lessons lesson-card
   :modules module-card
   :curricula curriculum-card})

(defn- learn-login-dialog
  []
  [:dialog {:id "learn-login-dialog"
            :aria-labelledby "learn-login-dialog-title"
            :class ["m-auto" "w-full" "max-w-md" "rounded-xl" "border" "border-border-gold/40"
                    "bg-surface-container-low" "text-text-primary" "shadow-2xl"
                    "backdrop:bg-canvas-base/80"]
            :data-effect "$learnLoginDialog ? (el.open || el.showModal()) : (el.open && el.close())"
            :data-on:close "$learnLoginDialog = false"
            :data-on:click "evt.target === el && ($learnLoginDialog = false)"}
   [:div {:class ["flex" "flex-col" "gap-4" "p-6"]}
    [:h2 {:id "learn-login-dialog-title"
          :class ["font-headline" "text-headline-md" "text-text-primary"]}
     "Log in to unlock this lesson"]
    [:p {:class ["font-body" "text-body-sm" "text-on-surface-variant" "text-pretty"]}
     "Become a GALT user and log in to unlock all lessons, take quizzes, track your progress, and earn OBJ rewards. No email or personal information needed."]
    [:div {:class ["flex" "flex-col-reverse" "sm:flex-row" "justify-end" "gap-3" "pt-2"]}
     [:button {:type "button"
               :data-on:click "$learnLoginDialog = false"
               :class buttons/secondary-dialog-classes}
      "Not now"]
     [:a {:href "/login?return_to=%2Flearn"
          :data-attr:href "'/login?return_to=' + encodeURIComponent($loginReturnTo || '/learn')"
          :class buttons/primary-dialog-classes}
      "Log in"]]]])

(defn- view
  [{:keys [view items logged-in?]}]
  (let [{:keys [eyebrow title noun empty-text]} (views view)]
    [:section {:class ["flex" "flex-col" "space-y-5"]}
     [:div {:class ["flex" "items-center" "justify-between"]}
      [:div
       [:span {:class ["font-label" "text-label-sm" "uppercase" "tracking-widest" "text-primary-fixed" "font-semibold" "block"]}
        eyebrow]
       [:h3 {:class ["font-headline" "text-headline-lg" "text-text-primary"]}
        title]]
      [:span {:class ["font-label" "text-label-sm" "text-text-muted" "uppercase"]}
       (if (= 1 (count items))
         (str "1 " noun)
         (str (count items) " " noun "s"))]]
     (if (empty? items)
       [:p {:class ["font-body" "text-body-md" "text-on-surface-variant"]} empty-text]
       [:div {:class ["grid" "grid-cols-1" "md:grid-cols-2" "lg:grid-cols-3" "gap-6"]}
        (map #((cards view) % logged-in?) items)])]))

(defn present
  [{:keys [logged-in?] :as catalog}]
  {:page-title "Learn"
   :content [:div (when-not logged-in?
                    {:data-signals (charred/write-json-str {:learnLoginDialog false
                                                            :loginReturnTo "/learn"})})
             (sub-header catalog)
             [:div {:class ["max-w-7xl" "mx-auto" "flex" "flex-col" "space-y-8" "pt-6" "md:pt-8"]}
              (filters catalog)
              (hero)
              (view catalog)]
             (when-not logged-in?
               (learn-login-dialog))]})
