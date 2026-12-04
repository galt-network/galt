(ns galt.learn.adapters.presentation.admin.preview
  (:require [galt.core.adapters.presentation-helpers :refer [render-markdown]]
            [galt.learn.domain.use-cases.publish :as publish]))

(defn- state-badge
  [state]
  (let [classes (case state
                  :published ["bg-primary/10" "text-primary-fixed"]
                  :scheduled ["bg-secondary-container/20" "text-secondary-fixed-dim"]
                  ["bg-surface-container-highest" "text-text-muted"])]
    [:span {:class (into ["px-2" "py-0.5" "rounded" "font-label-sm" "text-[11px]" "uppercase"] classes)}
     (publish/state-label state)]))

(defn- read-minutes
  [content]
  (max 1 (long (Math/ceil (/ (count (re-seq #"\S+" (str content))) 200)))))

(defn- video-block
  [url]
  (when url
    (if (re-find #"\.(mp4|webm)(\?|$)" url)
      [:video {:class ["w-full" "aspect-video" "rounded-lg" "border" "border-border-subtle" "bg-canvas-base"]
               :controls true
               :src url}]
      [:a {:class ["inline-flex" "items-center" "gap-2" "font-label-md" "text-label-md"
                   "text-primary-fixed" "underline"]
           :href url
           :target "_blank"
           :rel "noreferrer"}
       [:span {:class ["material-symbols-outlined" "text-[16px]"]} "play_circle"]
       "Watch the video"])))

(defn present
  [{:keys [lesson state]}]
  {:page-title (str "Preview: " (:title lesson))
   :content
   [:div {:class ["flex" "flex-col" "gap-8" "w-full" "max-w-3xl" "mx-auto" "py-10"]}
    [:div {:class ["flex" "items-center" "gap-3"]}
     (state-badge state)
     [:span {:class ["font-label-sm" "text-label-sm" "uppercase" "tracking-wider" "text-text-muted"]}
      "Admin preview"]]
    [:div {:class ["flex" "flex-col" "gap-3"]}
     [:p {:class ["font-label-sm" "text-label-sm" "uppercase" "tracking-wider" "text-text-muted"]}
      (str "Lessons / " (or (:module-title lesson) "No Module"))]
     [:h1 {:class ["font-display-lg" "text-display-lg" "font-bold" "text-text-primary" "tracking-tight"]}
      (:title lesson)]
     (when (seq (:summary lesson))
       [:p {:class ["font-body-lg" "text-body-lg" "text-on-surface-variant"]} (:summary lesson)])
     [:p {:class ["font-label-sm" "text-label-sm" "text-text-muted"]}
      (str (read-minutes (:content lesson)) " min read")]]
    (when (:thumbnail-url lesson)
      [:img {:class ["w-full" "aspect-video" "object-cover" "rounded-lg"
                     "border" "border-border-subtle"]
             :src (:thumbnail-url lesson)
             :alt (:title lesson)}])
    (video-block (:video-url lesson))
    [:div {:class ["lesson-article"]}
     (render-markdown (str (:content lesson)))]]})
