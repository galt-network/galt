(ns galt.learn.adapters.presentation.lesson
  (:require [clojure.string :as str]
            [galt.core.adapters.presentation-helpers :as presentation-helpers]
            [galt.core.views.new-layout :as layout]
            [galt.learn.adapters.presentation.admin.preview :as preview]
            [galt.learn.adapters.presentation.admin.studio :as studio]))

(defn not-found
  []
  {:page-title "Lesson not found"
   :content [:div {:class ["max-w-7xl" "mx-auto" "px-4" "py-16"]}
             [:h1 {:class ["font-headline-lg" "text-headline-lg" "text-text-primary"]}
              "Lesson not found"]
             [:a {:href "/learn" :class ["text-primary-fixed" "hover:underline"]}
              "Back to the curriculum"]]})

(defn- lesson-label
  [{:keys [module-title lesson-ordinal]}]
  (if module-title
    (str "Lesson " (format "%02d" lesson-ordinal))
    "Lesson"))

(defn- status-ribbon
  [{:keys [topics module-title module-ordinal] :as lesson}]
  [:section {:class ["w-full" "flex" "flex-col" "gap-4" "pb-6"]}
   [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-4"]}
    [:div {:class ["flex" "items-center" "gap-2" "font-label-md" "text-label-md" "text-on-surface-variant"]}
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
     [:span {:class ["inline-flex" "items-center" "gap-1.5" "px-2.5" "py-1" "rounded" "bg-surface-container-high" "text-primary-fixed" "font-label-sm" "text-label-sm" "tracking-wider" "uppercase"]}
      [:span {:class ["w-1.5" "h-1.5" "rounded-full" "bg-secondary" "animate-pulse"]}]
      "Not Started"]
     (map studio/topic-pill topics)]]])

(defn- progress-dock
  []
  [:div {:class ["p-3" "sm:p-4" "rounded-xl" "bg-surface-container-lowest" "shadow-md" "flex" "flex-col" "lg:flex-row" "lg:items-center" "justify-between" "gap-4"]}
   [:div {:class ["flex-1" "flex" "flex-col" "gap-2"]}
    [:div {:class ["flex" "items-center" "justify-between" "text-on-surface-variant" "font-label-sm" "text-label-sm"]}
     [:span {:class ["text-primary-fixed" "font-semibold"]} "0% COMPLETED"]]
    [:div {:class ["w-full" "h-1.5" "rounded-full" "bg-surface-container-high" "overflow-hidden"]}
     [:div {:class ["h-full" "bg-primary" "rounded-full" "transition-all" "duration-500" "shadow-sm"]
            :style "width: 0%;"}]]]])

(defn- hero
  [{:keys [title summary topics module-title module-ordinal]}]
  [:section {:class ["w-full" "flex" "flex-col" "gap-6" "pt-2" "pb-10"]}
   [:div {:class ["flex" "flex-col" "gap-3" "max-w-4xl"]}
    [:div {:class ["inline-flex" "flex-wrap" "items-center" "gap-2" "text-secondary" "font-label-md" "text-label-md" "tracking-widest" "uppercase"]}
     (when module-title
       [:span (str "Module " (format "%02d" module-ordinal) " • " module-title)])
     (when (and module-title (seq topics))
       [:span "•"])
     (when (seq topics)
       [:span {:class ["capitalize"]} (str/join " • " topics)])]
    [:h1 {:class ["font-headline-lg" "sm:text-[42px]" "sm:leading-[50px]" "text-text-primary" "tracking-tight" "font-serif" "font-bold" "text-headline-lg"]}
     title]
    [:p {:class ["font-body-lg" "text-on-surface-variant" "leading-relaxed" "text-[17px]" "leading-[27px]" "font-normal"]}
     summary]]])

(defn- metadata-strip
  [{:keys [read-minutes]}]
  [:div {:class ["flex" "flex-wrap" "items-center" "gap-4" "sm:gap-6" "py-3" "px-4" "rounded" "bg-surface-container" "font-label-sm" "text-label-sm" "text-on-surface-variant"]}
   [:div {:class ["flex" "items-center" "gap-1.5"]}
    (layout/icon ["text-body-sm" "text-primary-fixed"] "schedule")
    [:span (str "Estimated Read: " read-minutes " min")]]])

(defn- artwork
  [{:keys [thumbnail-url]}]
  (when thumbnail-url
    [:figure {:class ["w-full" "flex" "flex-col" "gap-2" "rounded-lg" "border" "border-border-subtle" "overflow-hidden" "bg-surface-container-lowest" "shadow-xl"]}
     [:div {:class ["relative" "w-full" "h-[320px]" "sm:h-[440px]" "overflow-hidden" "bg-surface-container-high"]}
      [:img {:alt "" :class ["w-full" "h-full" "object-cover"] :src thumbnail-url}]
      [:div {:class ["absolute" "inset-0" "bg-gradient-to-t" "from-surface-container-lowest" "via-transparent" "to-transparent" "opacity-90"]}]]]))

(defn- reading-column
  [{:keys [content]}]
  [:main {:class ["w-full" "flex" "flex-col" "gap-8"]}
   (if (str/blank? (str content))
     [:p {:class ["font-body-lg" "text-body-lg" "text-on-surface"]} "Lesson text coming soon."]
     [:div {:class ["lesson-article"]}
      (presentation-helpers/render-markdown (str content))])])

(defn- completion-ribbon
  [{:keys [next-lesson]}]
  [:section {:class ["w-full" "mt-6" "p-4" "sm:p-6" "rounded-xl" "bg-surface-container" "shadow-xl" "flex" "flex-col" "sm:flex-row" "items-center" "justify-between" "gap-4"]}
   [:div {:class ["flex" "items-center" "gap-3" "w-full" "sm:w-auto"]}
    [:a {:class ["font-body-sm" "text-body-sm" "text-on-surface-variant" "hover:text-primary" "transition-colors" "flex" "items-center" "gap-1"]
         :href "/learn"}
     (layout/icon ["text-body-md"] "west")
     [:span "Back to the curriculum"]]]
   (when next-lesson
     [:a {:class ["px-4" "py-2" "rounded" "bg-surface-container-high" "hover:bg-surface-bright" "text-primary-fixed" "font-headline-sm" "text-body-sm" "font-semibold" "flex" "items-center" "gap-2" "transition-colors"]
          :href (str "/learn/" (:slug next-lesson))}
      [:span (str "Next: " (:title next-lesson))]
      (layout/icon ["text-body-sm"] "arrow_forward")])])

(defn present
  [{:keys [title video-url] :as lesson}]
  {:page-title title
   :content (into [:div]
                  (keep identity
                        [(status-ribbon lesson)
                         (progress-dock)
                         (hero lesson)
                         (metadata-strip lesson)
                         (artwork lesson)
                         (some-> video-url preview/video-block)
                         (reading-column lesson)
                         (completion-ribbon lesson)]))})
