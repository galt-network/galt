(ns galt.learn.adapters.presentation.admin.preview
  (:require [galt.core.adapters.presentation-helpers :refer [markdown-image-resolver render-markdown]]
            [galt.core.views.new-layout :as layout]
            [galt.learn.adapters.presentation.quiz :as quiz]
            [galt.learn.domain.use-cases.learning-progress :as lp]
            [galt.learn.domain.use-cases.publish :as publish]))

(def default-lesson-thumbnail "/assets/images/default-lesson-thumbnail.png")

(defn- state-badge
  [state]
  (let [classes (case state
                  :published ["bg-primary/10" "text-primary-fixed"]
                  :scheduled ["bg-secondary-container/20" "text-secondary"]
                  ["bg-surface-container-highest" "text-text-muted"])]
    [:span {:class (into ["px-2" "py-0.5" "rounded" "font-label" "text-[11px]" "uppercase"] classes)}
     (publish/state-label state)]))

(defn read-minutes
  [content]
  (lp/read-minutes content))

(defn media-block
  [{:keys [title thumbnail-url video-url]}]
  (let [thumb (or (not-empty thumbnail-url) default-lesson-thumbnail)
        alt-text (or title "")]
    (if (not-empty video-url)
      [:figure {:id "lesson-media"
                :data-signals "{\"videoPlaying\": false}"
                :class ["w-full" "rounded-xl" "border" "border-border-gold/30" "overflow-hidden"
                        "bg-surface-container-low" "shadow-[0_4px_20px_rgba(0,0,0,0.5)]"]}
       [:div {:class ["relative" "w-full" "aspect-video" "bg-canvas-base" "overflow-hidden"]}
        [:button {:type "button"
                  :aria-label "Play lesson video"
                  :data-show "!$videoPlaying"
                  :data-on:click "$videoPlaying = true"
                  :class ["group" "relative" "block" "w-full" "h-full" "cursor-pointer" "text-left"]}
         [:img {:src thumb
                :alt alt-text
                :class ["w-full" "h-full" "object-cover" "opacity-85" "group-hover:opacity-100"
                        "transition-opacity" "duration-300"]}]
         [:div {:class ["absolute" "inset-0" "bg-gradient-to-t" "from-canvas-base/80"
                        "via-canvas-base/20" "to-transparent"]}]
         [:span {:class ["absolute" "inset-0" "flex" "items-center" "justify-center"]}
          [:span {:class ["w-16" "h-16" "rounded-full" "bg-primary" "text-on-primary"
                          "flex" "items-center" "justify-center"
                          "shadow-[0_0_24px_rgba(245,194,66,0.45)]"
                          "group-hover:bg-primary-fixed" "group-hover:scale-105"
                          "transition-all"]}
           (layout/icon ["text-[32px]" "ml-1"] "play_arrow")]]]
        [:video {:id "lesson-video-player"
                 :data-show "$videoPlaying"
                 :data-effect "$videoPlaying && el.play().catch(() => {})"
                 :controls true
                 :preload "metadata"
                 :poster thumb
                 :src video-url
                 :class ["w-full" "h-full" "object-contain" "bg-canvas-base"]}]]]
      [:figure {:id "lesson-media"
                :class ["w-full" "rounded-xl" "border" "border-border-gold/30" "overflow-hidden"
                        "bg-surface-container-low" "shadow-[0_4px_20px_rgba(0,0,0,0.5)]"]}
       [:div {:class ["relative" "w-full" "h-[320px]" "sm:h-[440px]" "overflow-hidden" "bg-surface-container-high"]}
        [:img {:src thumb
               :alt alt-text
               :class ["w-full" "h-full" "object-cover"]}]
        [:div {:class ["absolute" "inset-0" "bg-gradient-to-t" "from-surface-container-lowest"
                       "via-transparent" "to-transparent" "opacity-90"]}]]])))

(defn present
  [{:keys [lesson state asset-url]}]
  {:page-title (str "Preview: " (:title lesson))
   :content
   [:div {:class ["flex" "flex-col" "gap-8" "w-full" "max-w-3xl" "mx-auto" "py-10"]}
    [:div {:class ["flex" "items-center" "gap-3"]}
     (state-badge state)
     [:span {:class ["font-label" "text-label-sm" "uppercase" "tracking-wider" "text-text-muted"]}
      "Admin preview"]]
    [:div {:class ["flex" "flex-col" "gap-3"]}
     [:p {:class ["font-label" "text-label-sm" "uppercase" "tracking-wider" "text-text-muted"]}
      (str "Lessons / " (or (:module-title lesson) "No Module"))]
     [:h1 {:class ["font-display" "text-display-lg" "font-bold" "text-text-primary" "tracking-tight"]}
      (:title lesson)]
     (when (seq (:summary lesson))
       [:p {:class ["font-body" "text-body-lg" "text-on-surface-variant"]} (:summary lesson)])
     [:p {:class ["font-label" "text-label-sm" "text-text-muted"]}
      (str (read-minutes (:content lesson)) " min read")]]
    (media-block lesson)
    [:div {:class ["lesson-article" "prose" "prose-lg"]}
     (render-markdown (str (:content lesson))
                      (markdown-image-resolver (:markdown-images lesson) asset-url))]
    (when-let [q (quiz/enabled-quiz lesson)]
      (quiz/preview-card q))]})
