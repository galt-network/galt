(ns galt.learn.adapters.presentation.admin.studio)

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

(defn- draft-badge
  []
  [:span {:class ["px-2" "py-0.5" "rounded" "bg-surface-container-highest" "text-text-muted"
                  "font-label-sm" "text-[11px]" "uppercase"]}
   "Draft"])

(defn- topic-pill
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

(defn- lesson-row
  [lesson]
  [:tr {:class ["bg-surface-container-low/70" "hover:bg-surface-container" "transition-colors"]}
   (row-cell
     [:div {:class ["flex" "flex-col" "gap-1"]}
      [:a {:class ["font-headline-sm" "text-body-lg" "font-bold" "text-text-primary"
                   "hover:text-primary-fixed" "transition-colors"]
           :href (str "/learn/admin/lesson/" (:id lesson) "/edit")}
       (:title lesson)]
      (when (nil? (:publish-at lesson)) (draft-badge))])
   (row-cell (into [:div {:class ["flex" "flex-wrap" "gap-1.5"]}]
                   (map topic-pill (:topics lesson))))
   (row-cell [:span {:class ["text-text-muted"]} "—"])
   (row-cell [:span {:class ["text-text-muted"]} (if (:video-url lesson) "Video" "Text only")])
   (row-cell [:span {:class ["font-label-md" "text-label-md" "text-text-primary"]}
              (str (:reward-obj lesson) " OBJ")])
   (row-cell [:div {:class ["flex" "items-center" "justify-end"]} (edit-link lesson)])])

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

(defn present
  [model]
  {:page-title "Learn Studio"
   :content
   [:div {:class ["flex" "flex-col" "gap-10" "w-full" "py-10"]}
    [:header {:class ["flex" "flex-col" "gap-2"]}
     [:h1 {:class ["font-display-lg" "text-display-lg" "font-bold"
                   "text-text-primary" "tracking-tight"]}
      "Learn Studio"]
     [:p {:class ["font-body-md" "text-body-md" "text-on-surface-variant" "max-w-3xl"]}
      "Create, edit and publish Lessons. Group them into Modules and build Curricula from Modules."]]
    (sub-nav)
    (lessons-section model)
    (map pending-section (rest sections))]})
