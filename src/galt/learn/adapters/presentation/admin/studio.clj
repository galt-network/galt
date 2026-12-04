(ns galt.learn.adapters.presentation.admin.studio
  (:require [charred.api :as charred]
            [galt.learn.domain.use-cases.publish :as publish]))

(def ^:private lessons-per-page 5)

(def ^:private sections
  [{:id "lessons-inventory"
    :title "Lessons"
    :intro "Create, edit and publish Lessons."
    :action {:href "/learn/admin/lesson/new" :label "New Lesson"}
    :empty "No Lessons yet."}
   {:id "module-architecture"
    :title "Modules"
    :intro "Group Lessons into sequenced Modules."
    :empty "No Modules yet."}
   {:id "curriculums-section"
    :title "Curricula"
    :intro "Synthesize Modules into Curricula."
    :empty "No Curricula yet."}])

(defn- sub-nav-link
  [{:keys [id title]}]
  [:a {:class ["font-label-sm" "text-label-sm" "uppercase" "tracking-wider"
               "text-text-muted" "hover:text-primary-fixed" "transition-colors"]
       :href (str "#" id)}
   title])

(defn- sub-nav
  []
  (into [:nav {:class ["flex" "items-center" "gap-6" "h-10"
                       "border-b" "border-border-subtle"]}]
        (map sub-nav-link sections)))

(defn- action-button
  [{:keys [href label]}]
  [:a {:class ["inline-flex" "items-center" "gap-2" "px-4" "py-2"
               "font-label-md" "text-label-md" "uppercase" "tracking-wider"
               "bg-primary" "hover:bg-primary-hover" "text-on-primary" "rounded-lg"]
       :href href}
   label])

(defn- section-header
  [{:keys [title intro action]}]
  [:div {:class ["flex" "flex-col" "gap-3" "md:flex-row" "md:items-start" "md:justify-between"]}
   [:div {:class ["flex" "flex-col" "gap-1"]}
    [:h2 {:class ["font-headline-lg" "text-headline-lg" "font-bold" "text-text-primary"]} title]
    [:p {:class ["font-body-md" "text-body-md" "text-on-surface-variant"]} intro]]
   (when action (action-button action))])

(defn- empty-panel
  [text]
  [:div {:class ["flex" "items-center" "justify-center" "p-10"
                 "bg-surface-container-lowest" "border" "border-border-subtle" "rounded-lg"]}
   [:p {:class ["font-body-md" "text-body-md" "text-text-muted"]} text]])

(defn- stats-box
  [{:keys [lesson-count]}]
  [:div {:class ["grid" "gap-3" "bg-surface-container-lowest" "p-2" "rounded-lg" "shadow-xl" "md:grid-cols-3"]}
   [:div {:class ["bg-surface-container" "px-3.5" "py-2.5" "rounded-lg"
                  "flex" "flex-col" "items-center"]}
    [:span {:class ["font-label-sm" "text-label-sm" "uppercase" "text-text-muted"]} "Lessons"]
    [:span {:class ["font-label-md" "text-headline-sm" "font-bold" "text-text-primary"]} (str lesson-count)]]])

(defn- state-badge
  [state]
  (let [classes (case state
                  :published ["bg-primary/10" "text-primary-fixed"]
                  :scheduled ["bg-secondary-container/20" "text-secondary-fixed-dim"]
                  ["bg-surface-container-highest" "text-text-muted"])]
    [:span {:class (into ["px-2" "py-0.5" "rounded" "font-label-sm" "text-[11px]" "uppercase"] classes)}
     (publish/state-label state)]))

(defn topic-pill
  [topic]
  [:span {:class ["px-2" "py-0.5" "bg-surface-container-high" "rounded"
                  "text-text-primary" "font-label-sm" "text-[11px]" "uppercase"]}
   topic])

(defn- row-cell
  [& content]
  (into [:td {:class ["py-4" "px-4" "align-top"]}] content))

(defn- edit-link
  [lesson]
  [:a {:class ["p-1.5" "rounded-lg" "bg-surface-container-high" "text-on-surface-variant"
               "hover:text-primary-fixed" "transition-colors"]
       :title "Edit Lesson"
       :href (str "/learn/admin/lesson/" (:id lesson) "/edit")}
   [:span {:class ["material-symbols-outlined" "text-[16px]"]} "edit"]])

(defn- preview-link
  [lesson]
  [:a {:class ["p-1.5" "rounded-lg" "text-text-muted" "hover:text-primary-fixed" "transition-colors"]
       :title "Preview Lesson"
       :target "_blank"
       :rel "noreferrer"
       :href (str "/learn/admin/lesson/" (:id lesson) "/preview")}
   [:span {:class ["material-symbols-outlined" "text-[16px]"]} "visibility"]])

(defn- delete-button
  [lesson]
  [:button {:type "button"
            :title "Delete Lesson"
            :class ["p-1.5" "rounded-lg" "text-text-muted" "hover:text-status-error" "transition-colors"]
            :data-on:click (str "$deleteId = '" (:id lesson) "'")}
   [:span {:class ["material-symbols-outlined" "text-[16px]"]} "delete"]])

(defn- publish-toggle
  [lesson]
  (let [on? (not= :draft (:state lesson))
        track (if on?
                ["bg-primary" "justify-end"]
                ["bg-surface-container-highest" "justify-start"])
        classes (into ["inline-flex" "items-center" "w-9" "h-5" "p-0.5"
                       "rounded-full" "transition-colors"] track)
        knob [:span {:class ["block" "w-4" "h-4" "rounded-full" "bg-canvas-base"]}]]
    [:div {:class ["flex" "items-center" "justify-center"]}
     (if on?
       [:form {:method "POST" :action (str "/learn/admin/lesson/" (:id lesson) "/unpublish")}
        [:button {:type "submit" :role "switch" :aria-checked "true" :title "Unpublish"
                  :class classes}
         knob]]
       [:button {:type "button" :role "switch" :aria-checked "false" :title "Publish"
                 :class classes
                 :data-on:click (str "$publishId = '" (:id lesson) "'")}
        knob])]))

(defn- lesson-row
  [lesson]
  [:tr {:class ["bg-surface-container-low/70" "hover:bg-surface-container" "transition-colors"]}
   (row-cell
     [:div {:class ["flex" "flex-col" "gap-1"]}
      [:a {:class ["font-headline-sm" "text-body-lg" "font-bold" "text-text-primary"
                   "hover:text-primary-fixed" "transition-colors"]
           :href (str "/learn/admin/lesson/" (:id lesson) "/edit")}
       (:title lesson)]
      (state-badge (:state lesson))])
   (row-cell (into [:div {:class ["flex" "flex-wrap" "gap-1.5"]}]
                   (map topic-pill (:topics lesson))))
   (row-cell [:span {:class ["text-text-muted"]} "—"])
   (row-cell [:span {:class ["text-text-muted"]} (if (:video-url lesson) "Video" "Text only")])
   (row-cell [:span {:class ["font-label-md" "text-label-md" "text-text-primary"]}
              (str (:reward-obj lesson) " OBJ")])
   (row-cell (publish-toggle lesson))
   (row-cell [:div {:class ["flex" "items-center" "justify-end" "gap-1.5"]}
              (preview-link lesson)
              (edit-link lesson)
              (delete-button lesson)])])

(defn- lessons-table
  [lessons]
  [:div {:class ["bg-surface-container-lowest" "rounded-lg" "shadow-xl" "overflow-hidden"]}
   [:div {:class ["overflow-x-auto"]}
    [:table {:class ["w-full" "text-left" "font-body-sm" "text-body-sm"]}
     [:thead {:class ["bg-surface-container-low" "font-label-sm" "text-label-sm"
                      "uppercase" "text-text-muted" "tracking-wider"]}
      [:tr
       [:th {:class ["py-3.5" "px-4"]} "Lesson Title"]
       [:th {:class ["py-3.5" "px-4"]} "Topics"]
       [:th {:class ["py-3.5" "px-4"]} "Found in Modules"]
       [:th {:class ["py-3.5" "px-4"]} "Media"]
       [:th {:class ["py-3.5" "px-4"]} "Reward"]
       [:th {:class ["py-3.5" "px-4" "text-center"]} "Published"]
       [:th {:class ["py-3.5" "px-4" "text-right"]} "Actions"]]]
     (into [:tbody {:class ["divide-y" "divide-surface-container"]}]
           (map lesson-row lessons))]]])

(defn- pagination
  [{:keys [page pages]}]
  (let [link-class ["font-label-sm" "text-label-sm" "uppercase" "tracking-wider"
                    "text-primary-fixed" "hover:text-primary"]
        muted-class ["font-label-sm" "text-label-sm" "uppercase" "tracking-wider" "text-text-muted"]]
    [:div {:class ["flex" "items-center" "justify-between" "gap-4" "px-4" "py-3"
                   "border-t" "border-border-subtle"]}
     (if (> page 1)
       [:a {:class link-class :href (str "/learn/admin?page=" (dec page))} "‹ Previous"]
       [:span {:class muted-class} "‹ Previous"])
     [:span {:class muted-class} (str "Page " page " of " pages)]
     (if (< page pages)
       [:a {:class link-class :href (str "/learn/admin?page=" (inc page))} "Next ›"]
       [:span {:class muted-class} "Next ›"])]))

(defn- lessons-section
  [{:keys [lessons page pages lesson-count] :as model}]
  [:section {:id "lessons-inventory" :class ["flex" "flex-col" "gap-4"]}
   (section-header (first sections))
   (stats-box model)
   (if (empty? lessons)
     (empty-panel (:empty (first sections)))
     [:div {:class ["flex" "flex-col" "gap-0"]}
      (lessons-table lessons)
      (when (> pages 1) (pagination model))])])

(defn- pending-section
  [{:keys [id title intro empty]}]
  [:section {:id id :class ["flex" "flex-col" "gap-4"]}
   (section-header {:title title :intro intro})
   (empty-panel empty)])

(defn- notice-banner
  [notice]
  [:div {:class ["px-4" "py-3" "rounded-lg" "bg-primary/10" "border" "border-primary/60"
                 "font-label-md" "text-label-md" "uppercase" "tracking-wider" "text-primary-fixed"]}
   notice])

(defn- radio-card
  [{:keys [value label hint]}]
  [:label {:class ["flex" "items-start" "gap-2.5" "p-3" "rounded"
                   "bg-surface-container-lowest" "border" "border-border-subtle"
                   "hover:border-border-gold" "cursor-pointer" "transition-colors"]}
   [:input {:type "radio" :name "publish-timing" :value value
            :class ["accent-primary" "mt-0.5"]
            :data-on:change (str "$publishTiming = '" value "'")}]
   [:span {:class ["flex" "flex-col"]}
    [:span {:class ["font-label-sm" "text-label-sm" "uppercase" "text-text-primary"]} label]
    [:span {:class ["font-body-sm" "text-body-sm" "text-text-muted"]} hint]]])

(defn- publish-modal
  []
  [:div {:id "publish-modal"
         :class ["fixed" "inset-0" "z-50" "items-center" "justify-center"
                 "bg-canvas-base/80" "p-4"]
         :data-show "$publishId !== ''"}
   [:div {:class ["w-full" "max-w-lg" "flex" "flex-col" "gap-4" "p-6" "rounded-lg"
                  "bg-surface-container-low" "border" "border-border-gold/30"
                  "border-t-2" "border-t-primary" "shadow-xl"]}
    [:h2 {:class ["font-headline-md" "text-headline-md" "font-bold" "text-text-primary"]}
     "Publish Lesson"]
    [:form {:method "POST"
            :data-attr:action "'/learn/admin/lesson/' + $publishId + '/publish'"
            :class ["flex" "flex-col" "gap-4"]}
     [:div {:class ["grid" "gap-3" "md:grid-cols-2"]}
      (radio-card {:value "immediate" :label "Publish immediately" :hint "Goes live now."})
      (radio-card {:value "scheduled" :label "Schedule" :hint "Choose a date and hour (UTC)."})]
     [:div {:class ["flex" "items-center" "gap-2.5"]
            :data-show "$publishTiming === 'scheduled'"}
      [:input {:type "date" :name "publish-date" :required true
               :class ["bg-surface-container-lowest" "border" "border-border-subtle"
                       "text-on-surface" "px-3" "py-2" "rounded"]}]
      [:input {:type "time" :name "publish-hour" :required true
               :class ["bg-surface-container-lowest" "border" "border-border-subtle"
                       "text-on-surface" "px-3" "py-2" "rounded"]}]
      [:span {:class ["font-label-sm" "text-label-sm" "text-text-muted"]} "UTC"]]
     [:div {:class ["flex" "items-center" "justify-end" "gap-3"]}
      [:button {:type "button"
                :class ["px-4" "py-2" "rounded-lg" "border" "border-border-subtle"
                        "font-label-md" "text-label-md" "uppercase" "text-on-surface-variant"
                        "hover:border-border-gold"]
                :data-on:click "$publishId = ''"}
       "Cancel"]
      [:button {:type "submit"
                :class ["px-5" "py-2" "rounded-lg" "bg-primary" "hover:bg-primary-hover"
                        "text-on-primary" "font-label-md" "text-label-md" "font-bold" "uppercase"]}
       "Publish"]]]]])

(defn- delete-modal
  []
  [:div {:id "delete-modal"
         :class ["fixed" "inset-0" "z-50" "items-center" "justify-center"
                 "bg-canvas-base/80" "p-4"]
         :data-show "$deleteId !== ''"}
   [:div {:class ["w-full" "max-w-md" "flex" "flex-col" "gap-4" "p-6" "rounded-lg"
                  "bg-surface-container-low" "border" "border-border-gold/30"
                  "border-t-2" "border-t-primary" "shadow-xl"]}
    [:h2 {:class ["font-headline-md" "text-headline-md" "font-bold" "text-text-primary"]}
     "Delete Lesson"]
    [:p {:class ["font-body-md" "text-body-md" "text-on-surface-variant"]}
     "Deleting a Lesson cannot be undone."]
    [:form {:method "POST"
            :data-attr:action "'/learn/admin/lesson/' + $deleteId"
            :class ["flex" "items-center" "justify-end" "gap-3"]}
     [:input {:type "hidden" :name "_method" :value "DELETE"}]
     [:button {:type "button"
               :class ["px-4" "py-2" "rounded-lg" "border" "border-border-subtle"
                       "font-label-md" "text-label-md" "uppercase" "text-on-surface-variant"
                       "hover:border-border-gold"]
               :data-on:click "$deleteId = ''"}
      "Cancel"]
     [:button {:type "submit"
               :class ["px-5" "py-2" "rounded-lg" "bg-status-error"
                       "text-canvas-base" "font-label-md" "text-label-md" "font-bold" "uppercase"]}
      "Delete"]]]])

(defn present
  [model]
  {:page-title "Learn Studio"
   :content
   [:div {:class ["flex" "flex-col" "gap-10" "w-full" "py-10"]
          :data-signals (charred/write-json-str {:publishId ""
                                                 :deleteId ""
                                                 :publishTiming "immediate"})}
    [:header {:class ["flex" "flex-col" "gap-2"]}
     [:h1 {:class ["font-display-lg" "text-display-lg" "font-bold"
                   "text-text-primary" "tracking-tight"]}
      "Learn Studio"]
     [:p {:class ["font-body-md" "text-body-md" "text-on-surface-variant" "max-w-3xl"]}
      "Create, edit and publish Lessons. Group them into Modules and build Curricula from Modules."]]
    (when (:notice model) (notice-banner (:notice model)))
    (sub-nav)
    (lessons-section model)
    (map pending-section (rest sections))
    (publish-modal)
    (delete-modal)]})
