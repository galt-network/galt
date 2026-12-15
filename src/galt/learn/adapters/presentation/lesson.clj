(ns galt.learn.adapters.presentation.lesson
  (:require [charred.api :as charred]
            [clojure.string :as str]
            [galt.core.adapters.presentation-helpers :as presentation-helpers]
            [galt.core.views.new-layout :as layout]
            [galt.learn.adapters.presentation.admin.preview :as preview]
            [galt.learn.adapters.presentation.admin.studio :as studio]
            [galt.learn.adapters.presentation.quiz :as quiz]))

(defn not-found
  []
  {:page-title "Lesson not found"
   :content [:div {:class ["max-w-7xl" "mx-auto" "px-4" "py-16"]}
             [:h1 {:class ["font-headline" "text-headline-lg" "text-text-primary"]}
              "Lesson not found"]
             [:a {:href "/learn" :class ["text-primary-fixed" "hover:underline"]}
              "Back to the curriculum"]]})

(defn- lesson-label
  [{:keys [module-title lesson-ordinal]}]
  (if module-title
    (str "Lesson " (format "%02d" lesson-ordinal))
    "Lesson"))

(defn status-badge
  [lesson-status]
  (let [[dot-class text-class label]
        (case lesson-status
          :completed ["bg-status-success" "text-status-success" "Completed"]
          :in-progress ["bg-primary" "text-primary-fixed" "In Progress"]
          ["bg-secondary" "text-primary-fixed" "Not Started"])]
    [:span {:id "lesson-status-badge"
            :class ["inline-flex" "items-center" "gap-1.5" "px-2.5" "py-1" "rounded"
                    "bg-surface-container-high" text-class "font-label" "text-label-sm"
                    "tracking-wider" "uppercase"]}
     [:span {:class ["w-1.5" "h-1.5" "rounded-full" dot-class]}]
     label]))

(defn- status-ribbon
  [{:keys [topics module-title module-ordinal lesson-status] :as lesson}]
  [:section {:class ["w-full" "flex" "flex-col" "gap-4" "pb-6"]}
   [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-4"]}
    [:div {:class ["flex" "items-center" "gap-2" "font-label" "text-label-md" "text-on-surface-variant"]}
     [:a {:class ["hover:text-primary" "transition-colors" "flex" "items-center" "gap-1.5"]
          :href "/learn"}
      (layout/icon ["text-body-md"] "arrow_back")
      [:span "Learn"]]
     (when module-title
       [:span {:class ["text-border-gold"]} "/"])
     (when module-title
       [:span {:class ["text-on-surface-variant"]}
        (str "Module " (format "%02d" module-ordinal) ": " module-title)])
     [:span {:class ["text-border-gold"]} "/"]
     [:span {:class ["text-primary-fixed" "font-semibold"]} (lesson-label lesson)]]
    [:div {:class ["flex" "flex-wrap" "items-center" "gap-2" "sm:gap-3"]}
     (status-badge lesson-status)
     (map studio/topic-pill topics)]]])

(defn progress-dock
  [site-wide-pct]
  (let [pct (max 0 (min 100 (or site-wide-pct 0)))]
    [:div {:id "lesson-progress-dock"
           :class ["p-3" "sm:p-4" "rounded-xl" "bg-surface-container-lowest" "shadow-md" "flex" "flex-col" "lg:flex-row" "lg:items-center" "justify-between" "gap-4"]}
     [:div {:class ["flex-1" "flex" "flex-col" "gap-2"]}
      [:div {:class ["flex" "items-center" "justify-between" "text-on-surface-variant" "font-label" "text-label-sm"]}
       [:span {:class ["text-primary-fixed" "font-semibold"]} (str pct "% COMPLETED")]]
      [:div {:class ["w-full" "h-1.5" "rounded-full" "bg-surface-container-high" "overflow-hidden"]}
       [:div {:class ["h-full" "bg-primary" "rounded-full" "transition-all" "duration-500" "shadow-sm"]
              :style (str "width: " pct "%;")}]]]]))

(defn- hero
  [{:keys [title summary topics module-title module-ordinal]}]
  [:section {:class ["w-full" "flex" "flex-col" "gap-6" "pt-2" "pb-10"]}
   [:div {:class ["flex" "flex-col" "gap-3" "max-w-4xl"]}
    [:div {:class ["inline-flex" "flex-wrap" "items-center" "gap-2" "text-secondary" "font-label" "text-label-md" "tracking-widest" "uppercase"]}
     (when module-title
       [:span (str "Module " (format "%02d" module-ordinal) " • " module-title)])
     (when (and module-title (seq topics))
       [:span "•"])
     (when (seq topics)
       [:span {:class ["capitalize"]} (str/join " • " topics)])]
    [:h1 {:class ["font-headline" "sm:text-[42px]" "sm:leading-[50px]" "text-text-primary" "tracking-tight" "font-bold" "text-headline-lg"]}
     title]
    [:p {:class ["font-body" "text-on-surface-variant" "leading-relaxed" "text-[17px]" "leading-[27px]" "font-normal"]}
     summary]]])

(defn- metadata-strip
  [{:keys [read-minutes]}]
  [:div {:class ["flex" "flex-wrap" "items-center" "gap-4" "sm:gap-6" "py-3" "px-4" "rounded" "bg-surface-container" "font-label" "text-label-sm" "text-on-surface-variant"]}
   [:div {:class ["flex" "items-center" "gap-1.5"]}
    (layout/icon ["text-body-sm" "text-primary-fixed"] "schedule")
    [:span (str "Estimated Read: " read-minutes " min")]]])

(defn- reading-column
  [{:keys [content markdown-images asset-url]}]
  [:main {:class ["w-full" "flex" "flex-col" "gap-8"]}
   (if (str/blank? (str content))
     [:p {:class ["font-body" "text-body-lg" "text-on-surface"]} "Lesson text coming soon."]
     [:div {:class ["lesson-article" "prose prose-lg"]}
      (presentation-helpers/render-markdown
       (str content)
       (presentation-helpers/markdown-image-resolver markdown-images asset-url))])])

(defn- completion-ribbon
  [{:keys [next-lesson]}]
  [:section {:class ["w-full" "mt-6" "p-4" "sm:p-6" "rounded-xl" "bg-surface-container" "shadow-xl" "flex" "flex-col" "sm:flex-row" "items-center" "justify-between" "gap-4"]}
   [:div {:class ["flex" "items-center" "gap-3" "w-full" "sm:w-auto"]}
    [:a {:class ["font-body" "text-body-sm" "text-on-surface-variant" "hover:text-primary" "transition-colors" "flex" "items-center" "gap-1"]
         :href "/learn"}
     (layout/icon ["text-body-md"] "west")
     [:span "Back to the curriculum"]]]
   (when next-lesson
     [:a {:class ["px-4" "py-2" "rounded" "bg-surface-container-high" "hover:bg-surface-bright" "text-primary-fixed" "font-headline" "text-body-sm" "font-semibold" "flex" "items-center" "gap-2" "transition-colors"]
          :href (str "/learn/" (:slug next-lesson))}
      [:span (str "Next: " (:title next-lesson))]
      (layout/icon ["text-body-sm"] "arrow_forward")])])

(defn present
  [{:keys [title slug signed-in? quiz-state site-wide-pct reading-done?] :as lesson}]
  (let [enabled (quiz/enabled-quiz lesson)
        wrapper-classes ["flex" "flex-col" "gap-8" "w-full" "max-w-3xl" "mx-auto" "py-10"]
        datastar-setup (str "!$readingDone && document.visibilityState === 'visible' && @post('/learn/" slug "/progress/heartbeat')")
        wrapper-attrs (merge {:class wrapper-classes}
                             (if signed-in?
                               {:data-signals (charred/write-json-str {:readingDone (boolean reading-done?)})
                                :data-on-interval__duration.15s datastar-setup}
                         {}))]
    {:page-title title
     :content (into [:div wrapper-attrs]
                    (keep identity
                          [(status-ribbon lesson)
                           (progress-dock site-wide-pct)
                           (hero lesson)
                           (metadata-strip lesson)
                           (preview/media-block lesson)
                           (reading-column lesson)
                           (when enabled
                             (quiz/card {:slug slug
                                         :signed-in? signed-in?
                                         :quiz enabled
                                         :quiz-state quiz-state}))
                           (when (and enabled (not signed-in?))
                             (quiz/login-dialog slug))
                           (completion-ribbon lesson)]))}))
