(ns galt.learn.adapters.presentation.admin.studio
  (:require [charred.api :as charred]
            [clojure.string :as str]
            [galt.core.adapters.time-helpers :as th]
            [galt.core.views.new-layout :refer [icon]]
            [galt.learn.domain.use-cases.publish :as publish]
            [hiccup.util :as hu]))

(def ^:private sections
  [{:id "lessons-inventory"
    :title "Lessons"
    :intro "Create, edit and publish Lessons."
    :actions [{:label "Import materials" :kind :button
               :attrs {:data-on:click "$importOpen = true"}}
              {:href "/learn/admin/lesson/new" :label "New Lesson"}]
    :empty "No Lessons yet."}
   {:id "module-architecture"
    :title "Modules"
    :intro "Group Lessons into sequenced Modules."
    :action {:href "/learn/admin/module/new" :label "New Module"}
    :empty "No Modules yet."}
   {:id "curriculums-section"
    :title "Curricula"
    :intro "Synthesize Modules into Curricula."
    :action {:href "/learn/admin/curriculum/new" :label "New Curriculum"}
    :empty "No Curricula yet."}
   {:id "topic-suggestions"
    :title "Topic suggestions"
    :intro "Review Topic suggestions from Users and dismiss the ones you have handled."
    :empty "No suggestions yet."}])

(defn- sub-nav-link
  [{:keys [id title]}]
  [:a {:class ["font-label" "text-label-sm" "uppercase" "tracking-wider"
               "text-text-muted" "hover:text-primary-fixed" "transition-colors"]
       :href (str "#" id)}
   title])

(defn- sub-nav
  []
  (into [:nav {:class ["flex" "items-center" "gap-6" "h-10"
                       "border-b" "border-border-subtle"]}]
        (map sub-nav-link sections)))

(def ^:private secondary-action-classes
  ["inline-flex" "items-center" "gap-2" "px-4" "py-2"
   "font-label" "text-label-md" "uppercase" "tracking-wider"
   "bg-surface-container-high" "hover:bg-surface-container-highest"
   "border" "border-border-gold/30" "text-text-primary" "rounded-lg"])

(defn- action-button
  [{:keys [href label kind attrs]}]
  (if (= kind :button)
    (into [:button (merge {:type "button" :class secondary-action-classes} attrs)] [label])
    [:a {:class ["inline-flex" "items-center" "gap-2" "px-4" "py-2"
                 "font-label" "text-label-md" "uppercase" "tracking-wider"
                 "bg-primary" "hover:text-on-primary-fixed" "hover:bg-primary-fixed"
                 "text-on-primary" "rounded-lg"]
         :href href}
     label]))

(defn- section-header
  [{:keys [title intro action actions]}]
  (let [actions (cond (seq actions) actions
                      action [action]
                      :else [])]
    [:div {:class ["flex" "flex-col" "gap-3" "md:flex-row" "md:items-start" "md:justify-between"]}
     [:div {:class ["flex" "flex-col" "gap-1"]}
      [:h2 {:class ["font-headline" "text-headline-lg" "font-bold" "text-text-primary"]} title]
      [:p {:class ["font-body" "text-body-md" "text-on-surface-variant"]} intro]]
     (when (seq actions)
       (into [:div {:class ["flex" "flex-wrap" "items-center" "gap-2"]}]
             (map action-button actions)))]))

(defn- empty-panel
  [text]
  [:div {:class ["flex" "items-center" "justify-center" "p-10"
                 "bg-surface-container-lowest" "border" "border-border-subtle" "rounded-lg"]}
   [:p {:class ["font-body" "text-body-md" "text-text-muted"]} text]])

(defn- stat-tile
  [label value]
  [:div {:class ["bg-surface-container" "px-3.5" "py-2.5" "rounded-lg"
                 "flex" "flex-col" "items-center"]}
   [:span {:class ["font-label" "text-label-sm" "uppercase" "text-text-muted"]} label]
   [:span {:class ["font-label" "text-headline-sm" "font-bold" "text-text-primary"]} (str (or value 0))]])

(defn- stats-box
  [{:keys [lesson-count module-count curriculum-count]}]
  [:div {:class ["grid" "gap-3" "bg-surface-container-lowest" "p-2" "rounded-lg" "shadow-xl" "md:grid-cols-3"]}
   (stat-tile "Lessons" lesson-count)
   (stat-tile "Modules" module-count)
   (stat-tile "Curricula" curriculum-count)])

(defn- state-badge
  [state]
  [:span {:class (case state
                   :published ["px-2" "py-0.5" "rounded" "bg-primary/10" "text-primary-fixed"
                               "font-label" "text-[11px]" "uppercase"]
                   :scheduled ["px-2" "py-0.5" "rounded" "bg-secondary-container/20" "text-secondary"
                               "font-label" "text-[11px]" "uppercase"]
                   ["px-2" "py-0.5" "rounded" "bg-surface-container-highest" "text-on-surface-variant"
                    "font-label" "text-[11px]" "uppercase"])}
   (publish/state-label (or state :draft))])

(defn topic-pill
  [topic]
  [:span {:class ["px-2" "py-0.5" "font-label" "text-[11px]" "capitalize"
                  "bg-surface-container-high" "text-text-primary" "rounded"]}
   topic])

(defn- topics-row
  [topics]
  (when (seq topics)
    (into [:div {:class ["flex" "flex-wrap" "gap-2"]}] (map topic-pill topics))))

(defn- row-cell
  [& content]
  (into [:td {:class ["py-4" "px-4" "align-top"]}] content))

(defn- preview-link
  [lesson]
  [:a {:class ["p-1.5" "rounded-lg" "text-text-muted" "hover:text-text-primary" "transition-colors"]
       :title "Preview Lesson"
       :target "_blank"
       :rel "noopener"
       :href (str "/learn/admin/lesson/" (:id lesson) "/preview")}
   (icon ["text-[16px]"] "visibility")])

(defn- edit-link
  [{:keys [kind id]}]
  [:a {:class ["p-1.5" "rounded-lg" "bg-surface-container-high" "text-on-surface-variant"
               "hover:text-primary-fixed" "transition-colors"]
       :title (str "Edit " (str/capitalize kind))
       :href (str "/learn/admin/" kind "/" id "/edit")}
   (icon ["text-[16px]"] "edit")])

(defn- delete-button
  [{:keys [kind id]}]
  [:button {:type "button"
            :class ["p-1.5" "rounded-lg" "text-text-muted" "hover:text-status-error" "transition-colors"]
            :title (str "Delete " (str/capitalize kind))
            :data-on:click (str "$deleteKind = '" kind "'; $deleteId = '" id "'")}
   (icon ["text-[16px]"] "delete")])

(defn- publish-toggle
  [{:keys [kind id state]}]
  (if (= state :draft)
    [:button {:type "button"
              :role "switch"
              :aria-checked "false"
              :aria-label "Publish"
              :class ["w-9" "h-5" "rounded-full" "bg-surface-container-highest" "relative" "transition-colors"]
              :data-on:click (str "$publishKind = '" kind "'; $publishId = '" id "'")}
     [:span {:class ["absolute" "top-[2px]" "left-[2px]" "w-4" "h-4" "rounded-full" "bg-text-muted"]}]]
    [:form {:method "POST"
            :action (str "/learn/admin/" kind "/" id "/unpublish")}
     [:button {:type "submit"
               :role "switch"
               :aria-checked "true"
               :aria-label "Unpublish"
               :class ["w-9" "h-5" "rounded-full" "bg-primary" "relative" "shadow-[0_0_8px_rgba(245,194,66,0.3)]"]}
      [:span {:class ["absolute" "top-[2px]" "right-[2px]" "w-4" "h-4" "rounded-full" "bg-text-primary"]}]]]))

(defn- lesson-row
  [lesson]
  [:tr {:class ["bg-surface-container-low/70" "hover:bg-surface-container" "transition-colors"]}
   (row-cell
     [:div {:class ["flex" "flex-col" "gap-1"]}
      [:a {:class ["font-headline" "text-body-lg" "font-bold" "text-text-primary"
                   "hover:text-primary-fixed" "transition-colors"]
           :href (str "/learn/admin/lesson/" (:id lesson) "/edit")}
       (:title lesson)]
      (when (= :draft (:state lesson)) (state-badge :draft))])
   (row-cell (topics-row (:topics lesson)))
   (row-cell [:span {:class ["text-on-surface-variant"]}
              (if (seq (:found-in lesson)) (str/join ", " (:found-in lesson)) "—")])
   (row-cell [:span {:class ["text-on-surface-variant"]}
              (if (or (:video-url lesson) (:video-key lesson)) "Video" "Text only")])
   (row-cell [:span {:class ["font-label" "text-label-md" "text-text-primary"]}
              (str (:reward-obj lesson) " OBJ")])
   (row-cell [:div {:class ["flex" "justify-center"]}
              (publish-toggle {:kind "lesson" :id (:id lesson) :state (:state lesson)})])
   (row-cell [:div {:class ["flex" "items-center" "justify-end" "gap-1"]}
              (preview-link lesson) (edit-link {:kind "lesson" :id (:id lesson)}) (delete-button {:kind "lesson" :id (:id lesson)})])])

(defn- lessons-table
  [lessons]
  [:div {:class ["bg-surface-container-lowest" "rounded-lg" "shadow-xl" "overflow-hidden"]}
   [:div {:class ["overflow-x-auto"]}
    [:table {:class ["w-full" "text-left" "font-body" "text-body-sm"]}
     [:thead {:class ["bg-surface-container-low" "font-label" "text-label-sm"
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

(defn- publish-when
  [publish-at]
  (cond
    (nil? publish-at) "Draft"
    (.isAfter ^java.time.LocalDateTime publish-at (java.time.LocalDateTime/now))
    (str "Scheduled " (subs (str publish-at) 0 16))
    :else (str "Published " (subs (str publish-at) 0 16))))

(defn- card
  [kind item]
  (let [{:keys [title summary topics state publish-at thumbnail-url]} item]
    [:article {:class ["bg-surface-container-low" "rounded-lg" "p-5" "flex" "flex-col" "gap-4"
                       "border" "border-border-subtle" "shadow-xl"]}
     (when (not-empty thumbnail-url)
       [:div {:class ["h-32" "w-full" "rounded-lg" "overflow-hidden" "relative"
                      "bg-surface-container-highest"]}
        [:img {:src thumbnail-url :alt "" :class ["w-full" "h-full" "object-cover"]}]
        [:div {:class ["absolute" "inset-0" "bg-gradient-to-t" "from-black/50" "to-transparent"]}]])
     [:div {:class ["flex" "items-start" "justify-between" "gap-2"]}
      [:a {:class ["font-headline" "text-headline-md" "font-bold" "text-text-primary"
                   "hover:text-primary-fixed" "transition-colors" "leading-snug"]
           :href (str "/learn/admin/" kind "/" (:id item) "/edit")}
       title]
      (state-badge state)]
     [:p {:class ["font-body" "text-body-sm" "text-on-surface-variant" "line-clamp-2"]} summary]
     (topics-row topics)
     [:div {:class ["flex" "items-center" "gap-2" "p-3" "bg-surface-container" "rounded-lg"
                    "font-label" "text-label-sm" "uppercase" "text-on-surface-variant"]}
      [:span {:class ["w-2" "h-2" "rounded-full" (if (= :scheduled state) "bg-secondary" "bg-primary")]}]
      (publish-when publish-at)]
   (case kind
     "module" (when (seq (:lessons item))
                [:ol {:class ["flex" "flex-col" "gap-2"]}
                 (map-indexed
                   (fn [i lesson]
                     [:li {:class ["flex" "items-center" "gap-2" "p-2" "bg-surface-container-lowest" "rounded-lg"]}
                      [:span {:class ["font-label" "text-label-sm" "text-text-muted"]} (str (inc i) ".")]
                      [:span {:class ["font-label" "text-label-sm" "text-text-primary" "truncate"]} (:title lesson)]
                      (when (= :draft (publish/state lesson (java.time.LocalDateTime/now)))
                        [:span {:class ["ml-auto" "text-[11px]" "text-on-surface-variant" "uppercase" "font-label"]} "Draft"])])
                   (:lessons item))])
     "curriculum" (when (seq (:modules item))
                    (into [:div {:class ["flex" "flex-col" "gap-2"]}]
                          (map (fn [module]
                                 [:div {:class ["flex" "items-center" "gap-2" "p-2"
                                                "bg-surface-container-lowest" "rounded-lg"]}
                                  (icon ["text-[16px]" "text-primary"] "folder")
                                  [:span {:class ["font-label" "text-label-sm" "text-text-primary" "truncate"]}
                                   (:title module)]])
                               (:modules item)))))
   [:div {:class ["flex" "items-center" "justify-between" "gap-2" "pt-3" "mt-auto"
                  "border-t" "border-border-subtle"]}
    [:div {:class ["flex" "items-center" "gap-1"]}
     (edit-link {:kind kind :id (:id item)})
     (delete-button {:kind kind :id (:id item)})]
    (publish-toggle {:kind kind :id (:id item) :state state})]]))

(defn- card-grid
  [kind items]
  [:div {:class ["grid" "grid-cols-1" "md:grid-cols-2" "lg:grid-cols-3" "gap-6"]}
   (map (partial card kind) items)])

(defn- pagination
  [{:keys [page pages param]}]
  (let [link-class ["font-label" "text-label-sm" "uppercase" "tracking-wider"
                    "text-primary-fixed" "hover:text-primary"]
        muted-class ["font-label" "text-label-sm" "uppercase" "tracking-wider" "text-text-muted"]]
    [:div {:class ["flex" "items-center" "justify-between" "gap-4" "px-4" "py-3"
                   "border-t" "border-border-subtle"]}
     (if (> page 1)
       [:a {:class link-class :href (str "/learn/admin?" param "=" (dec page))} "‹ Previous"]
       [:span {:class muted-class} "‹ Previous"])
     [:span {:class muted-class} (str "Page " page " of " pages)]
     (if (< page pages)
       [:a {:class link-class :href (str "/learn/admin?" param "=" (inc page))} "Next ›"]
       [:span {:class muted-class} "Next ›"])]))

(defn- lessons-section
  [{:keys [lessons pages] :as model}]
  [:section {:id "lessons-inventory" :class ["flex" "flex-col" "gap-4"]}
   (section-header (first sections))
   (stats-box model)
   (if (empty? lessons)
     (empty-panel (:empty (first sections)))
     [:div {:class ["flex" "flex-col" "gap-0"]}
      (lessons-table lessons)
      (when (> pages 1) (pagination {:page (:page model) :pages pages :param "page"}))])])

(defn- modules-section
  [{:keys [modules module-count]}]
  (let [[shown more] (split-at 3 modules)]
    [:section {:id "module-architecture" :class ["flex" "flex-col" "gap-4"]}
     (section-header (second sections))
     (if (empty? modules)
       (empty-panel (:empty (second sections)))
       [:div {:class ["flex" "flex-col" "gap-4"]}
        (card-grid "module" shown)
        (when (seq more)
          [:details {:class ["flex" "flex-col" "gap-4"]}
           [:summary {:class ["cursor-pointer" "font-label" "text-label-sm" "uppercase"
                              "tracking-wider" "text-primary-fixed"]}
            (str "Show all (" (or module-count (count modules)) ")")]
           (card-grid "module" more)])])]))

(defn- curricula-section
  [{:keys [curricula curricula-page curricula-pages]}]
  [:section {:id "curriculums-section" :class ["flex" "flex-col" "gap-4"]}
   (section-header (nth sections 2))
   (if (empty? curricula)
     (empty-panel (:empty (nth sections 2)))
     [:div {:class ["flex" "flex-col" "gap-4"]}
      (card-grid "curriculum" curricula)
      (when (> curricula-pages 1)
        (pagination {:page curricula-page :pages curricula-pages :param "curricula-page"}))])])

(defn- suggestion-row
  [{:keys [id title description author-name created-at]}]
  [:tr {:class ["bg-surface-container-low/70" "hover:bg-surface-container" "transition-colors"]}
   (row-cell [:span {:class ["font-headline" "text-body-lg" "font-bold" "text-text-primary"]}
              title])
   (row-cell [:p {:class ["font-body" "text-body-sm" "text-on-surface-variant" "max-w-2xl"
                          "whitespace-pre-line"]}
              description])
   (row-cell (when author-name
               [:span {:class ["suggestion-author" "font-label" "text-label-md" "text-text-primary"]}
                author-name]))
   (row-cell [:span {:class ["font-label" "text-label-md" "text-text-muted"]}
              (some-> created-at th/short-format)])
   (row-cell [:form {:method "POST"
                     :action (str "/learn/topic-suggestions/" id)
                     :class ["flex" "justify-end"]}
              [:input {:type "hidden" :name "_method" :value "DELETE"}]
              [:button {:type "submit"
                        :class ["px-3" "py-1.5" "rounded-lg" "border" "border-border-subtle"
                                "font-label" "text-label-sm" "uppercase" "tracking-wider"
                                "text-text-muted" "hover:text-status-error"
                                "hover:border-status-error/40" "transition-colors"]}
               "Dismiss"]])])

(defn- suggestions-table
  [suggestions]
  [:div {:class ["bg-surface-container-lowest" "rounded-lg" "shadow-xl" "overflow-hidden"]}
   [:div {:class ["overflow-x-auto"]}
    [:table {:class ["w-full" "text-left" "font-body" "text-body-sm"]}
     [:thead {:class ["bg-surface-container-low" "font-label" "text-label-sm"
                      "uppercase" "text-text-muted" "tracking-wider"]}
      [:tr
       [:th {:class ["py-3.5" "px-4"]} "Topic"]
       [:th {:class ["py-3.5" "px-4"]} "Description"]
       [:th {:class ["py-3.5" "px-4"]} "Author"]
       [:th {:class ["py-3.5" "px-4"]} "Submitted"]
       [:th {:class ["py-3.5" "px-4" "text-right"]} "Actions"]]]
     (into [:tbody {:class ["divide-y" "divide-surface-container"]}]
           (map suggestion-row suggestions))]]])

(defn- suggestions-section
  [{:keys [topic-suggestions]}]
  [:section {:id "topic-suggestions" :class ["flex" "flex-col" "gap-4"]}
   (section-header (nth sections 3))
   (if (empty? topic-suggestions)
     (empty-panel (:empty (nth sections 3)))
     (suggestions-table topic-suggestions))])

(defn- notice-banner
  [notice]
  (when notice
    [:div {:class ["px-4" "py-3" "rounded-lg" "bg-primary/10" "border" "border-primary/30"
                   "font-body" "text-body-sm" "text-primary-fixed"]}
     notice]))

(defn- radio-card
  [{:keys [name value label hint checked?]}]
  [:label {:class ["flex" "items-start" "gap-2.5" "p-3" "rounded-lg" "cursor-pointer"
                   "bg-surface-container-lowest" "border"
                   (if checked? "border-primary" "border-border-subtle")]}
   [:input {:type "radio" :name name :value value :class ["mt-0.5"] :checked checked?
            :data-on:change (str "$publishTiming = '" value "'")}]
   [:span {:class ["flex" "flex-col"]}
    [:span {:class ["font-label" "text-label-md" "uppercase" "text-text-primary"]} label]
    [:span {:class ["font-body" "text-body-sm" "text-text-muted"]} hint]]])

(defn- publish-modal
  []
  [:div {:class ["fixed" "inset-0" "z-50" "items-center" "justify-center" "bg-black/80" "p-4"]
         :data-show "$publishId !== ''"}
   [:div {:class ["w-full" "max-w-xl" "bg-surface-container-lowest" "border" "border-border-subtle"
                  "border-t-2" "border-t-primary" "rounded-lg" "p-6" "flex" "flex-col" "gap-5"]}
    [:div {:class ["flex" "items-start" "justify-between" "gap-4"]}
     [:h2 {:class ["font-headline" "text-headline-md" "font-bold" "text-text-primary"]}
      "Publish"]
     [:button {:type "button" :aria-label "Close"
               :class ["p-1.5" "rounded-lg" "text-text-muted" "hover:text-primary-fixed"]
               :data-on:click "$publishId = ''"}
      (icon [] "close")]]
    [:form {:method "POST"
            :class ["flex" "flex-col" "gap-4"]
            :data-attr:action "'/learn/admin/' + $publishKind + '/' + $publishId + '/publish'"}
     (radio-card {:name "publish-timing" :value "immediate" :label "Publish immediately"
                  :hint "Make it available now."})
     (radio-card {:name "publish-timing" :value "scheduled" :label "Schedule"
                  :hint "Pick a future date and hour (UTC)."})
     [:div {:class ["flex" "items-center" "gap-2.5"]
            :data-show "$publishTiming === 'scheduled'"}
      [:input {:type "date" :name "publish-date" :class ["bg-surface-container-low" "border"
                                                         "border-border-subtle" "rounded" "px-3" "py-1.5"]}]
      [:input {:type "time" :name "publish-hour" :class ["bg-surface-container-low" "border"
                                                         "border-border-subtle" "rounded" "px-3" "py-1.5"]}]
      [:span {:class ["font-label" "text-label-sm" "text-text-muted"]} "UTC"]]
     [:div {:class ["flex" "items-center" "justify-end" "gap-2"]}
      [:button {:type "button"
                :class ["px-4" "py-2" "rounded-lg" "border" "border-border-subtle"
                        "font-label" "text-label-md" "uppercase" "text-text-muted"]
                :data-on:click "$publishId = ''"}
       "Cancel"]
      [:button {:type "submit"
                :class ["px-5" "py-2.5" "rounded-lg" "bg-primary" "hover:text-on-primary-fixed" "hover:bg-primary-fixed"
                        "text-on-primary" "font-label" "text-label-md" "uppercase"]}
       "Publish"]]]]])

(defn- delete-modal
  []
  [:div {:class ["fixed" "inset-0" "z-50" "items-center" "justify-center" "bg-black/80" "p-4"]
         :data-show "$deleteId !== ''"}
   [:div {:class ["w-full" "max-w-md" "bg-surface-container-lowest" "border" "border-border-subtle"
                  "border-t-2" "border-t-status-error" "rounded-lg" "p-6" "flex" "flex-col" "gap-5"]}
    [:h2 {:class ["font-headline" "text-headline-md" "font-bold" "text-text-primary"]}
     "Delete this item?"]
    [:p {:class ["font-body" "text-body-md" "text-on-surface-variant"]}
     "This cannot be undone."]
    [:form {:method "POST" :class ["flex" "items-center" "justify-end" "gap-2"]
            :data-attr:action "'/learn/admin/' + $deleteKind + '/' + $deleteId"}
     [:input {:type "hidden" :name "_method" :value "DELETE"}]
     [:button {:type "button"
               :class ["px-4" "py-2" "rounded-lg" "border" "border-border-subtle"
                       "font-label" "text-label-md" "uppercase" "text-text-muted"]
               :data-on:click "$deleteId = ''"}
      "Cancel"]
     [:button {:type "submit"
               :class ["px-5" "py-2.5" "rounded-lg" "bg-status-error" "text-canvas-base"
                       "font-label" "text-label-md" "uppercase"]}
      "Delete"]]]])

(defn- import-error-list
  [errors]
  (when (seq errors)
    [:div {:id "import-errors"
           :role "alert"
           :aria-live "assertive"
           :tabindex "-1"
           :data-effect "el.focus()"
           :class ["flex" "flex-col" "gap-2" "p-4" "rounded-lg"
                   "bg-status-error/10" "border" "border-status-error/40"]}
     [:h3 {:class ["font-label" "text-label-md" "uppercase" "tracking-wider" "text-status-error"]}
      "The package could not be imported"]
     [:ul {:class ["flex" "flex-col" "gap-1.5" "font-body" "text-body-sm" "text-text-primary"]}
      (for [error errors] [:li error])]]))

(defn- import-package-name-script
  []
  [:script (hu/raw-string
            (str "(function(){var f=document.getElementById('import-package-files');"
                 "if(!f)return;f.addEventListener('change',function(){"
                 "var n=document.getElementById('import-package-name');"
                 "if(!n)return;var file=f.files&&f.files[0];"
                 "n.value=file&&file.webkitRelativePath?file.webkitRelativePath.split('/')[0]:'';"
                 "});})()"))])

(defn- import-source-radio
  [{:keys [value label hint checked?]}]
  [:label {:class ["flex" "items-start" "gap-2.5" "p-3" "rounded-lg" "cursor-pointer"
                   "bg-surface-container-lowest" "border"
                   (if checked? "border-primary" "border-border-subtle")]}
   [:input {:type "radio" :name "source" :value value
            :class ["mt-0.5"] :checked checked?
            :data-on:change (str "$importSource = '" value "'")}]
   [:span {:class ["flex" "flex-col"]}
    [:span {:class ["font-label" "text-label-md" "uppercase" "text-text-primary"]} label]
    [:span {:class ["font-body" "text-body-sm" "text-text-muted"]} hint]]])

(defn- import-modal
  [{:keys [import-errors import-kind import-source import-github-url]}]
  (let [source (if (#{"zip" "github"} import-source) import-source "folder")]
    [:dialog {:id "import-modal"
              :aria-labelledby "import-modal-title"
              :class ["m-auto" "w-full" "max-w-xl" "rounded-lg"
                      "border" "border-border-subtle" "border-t-2" "border-t-primary"
                      "bg-surface-container-lowest" "text-text-primary" "p-6"
                      "backdrop:bg-canvas-base/80"]
              :data-effect "$importOpen ? (el.open || el.showModal()) : (el.open && el.close())"
              :data-on:cancel__prevent "$importOpen = false"}
     [:form {:method "POST"
             :action "/learn/admin/import"
             :enctype "multipart/form-data"
             :class ["flex" "flex-col" "gap-5"]}
      [:div {:class ["flex" "items-start" "justify-between" "gap-4"]}
       [:h2 {:id "import-modal-title"
             :class ["font-headline" "text-headline-md" "font-bold" "text-text-primary"]}
        "Import materials"]
       [:button {:type "button" :aria-label "Close import dialog"
                 :class ["p-1.5" "rounded-lg" "text-text-muted" "hover:text-primary-fixed"]
                 :data-on:click "$importOpen = false"}
        (icon [] "close")]]
      [:fieldset {:class ["flex" "flex-col" "gap-2"]}
       [:legend {:class ["font-label" "text-label-sm" "uppercase" "tracking-wider"
                         "text-on-surface-variant"]}
        "1. Content type"]
       [:label {:for "import-kind"
                :class ["font-body" "text-body-sm" "text-text-primary"]}
        "Content type"]
       [:select {:id "import-kind" :name "kind"
                 :class ["w-full" "bg-surface-container-lowest" "border" "border-border-subtle"
                         "text-on-surface" "font-body" "text-body-md" "px-4" "py-3" "rounded"
                         "focus:outline-none" "focus:border-border-gold"]}
        [:option {:value "lesson" :selected (or (nil? import-kind) (= "lesson" import-kind))}
         "Lesson"]
        [:option {:value "module" :selected (= "module" import-kind)}
         "Module"]
        [:option {:value "curriculum" :selected (= "curriculum" import-kind)}
         "Curriculum"]]]
      [:fieldset {:class ["flex" "flex-col" "gap-2"]}
       [:legend {:class ["font-label" "text-label-sm" "uppercase" "tracking-wider"
                         "text-on-surface-variant"]}
        "2. Package folder, ZIP or GitHub folder URL"]
       [:div {:class ["grid" "gap-2" "md:grid-cols-3"]}
        (import-source-radio {:value "folder" :label "Folder"
                              :hint "Pick the package folder."
                              :checked? (= "folder" source)})
        (import-source-radio {:value "zip" :label "ZIP file"
                              :hint "Choose a .zip of the package folder."
                              :checked? (= "zip" source)})
        (import-source-radio {:value "github" :label "GitHub folder URL"
                              :hint "Paste a public GitHub folder URL."
                              :checked? (= "github" source)})]
       [:div {:class ["flex" "flex-col" "gap-2"]
              :data-show "$importSource === 'folder'"}
        [:label {:for "import-package-files"
                 :class ["font-body" "text-body-sm" "text-text-primary"]}
         "Package folder"]
        [:input {:id "import-package-files"
                 :type "file"
                 :name "package-files"
                 :webkitdirectory true
                 :directory true
                 :multiple true
                 :class ["w-full" "bg-surface-container-lowest" "border" "border-border-subtle"
                         "text-on-surface" "font-body" "text-body-sm" "px-3" "py-2.5" "rounded"
                         "focus:outline-none" "focus:border-border-gold"]}]
        [:p {:class ["font-body" "text-body-sm" "text-text-muted"]}
         "Choose the folder containing README.md at its root. Its folder structure and name are kept."]]
       [:div {:class ["flex" "flex-col" "gap-2"]
              :data-show "$importSource === 'zip'"}
        [:label {:for "import-package-zip"
                 :class ["font-body" "text-body-sm" "text-text-primary"]}
         "Package ZIP file"]
        [:input {:id "import-package-zip"
                 :type "file"
                 :name "package-zip"
                 :accept ".zip,application/zip"
                 :class ["w-full" "bg-surface-container-lowest" "border" "border-border-subtle"
                         "text-on-surface" "font-body" "text-body-sm" "px-3" "py-2.5" "rounded"
                         "focus:outline-none" "focus:border-border-gold"]}]
        [:p {:class ["font-body" "text-body-sm" "text-text-muted"]}
         "Choose a .zip file of the package folder. The archive must contain one top-level folder with README.md at its root."]]
       [:div {:class ["flex" "flex-col" "gap-2"]
              :data-show "$importSource === 'github'"}
        [:label {:for "import-github-url"
                 :class ["font-body" "text-body-sm" "text-text-primary"]}
         "Public GitHub folder URL"]
        [:input {:id "import-github-url"
                 :type "url"
                 :name "github-url"
                 :value (or import-github-url "")
                 :placeholder "https://github.com/<owner>/<repo>/tree/<ref>/<path>"
                 :aria-describedby "import-github-url-hint"
                 :class ["w-full" "bg-surface-container-lowest" "border" "border-border-subtle"
                         "text-on-surface" "font-body" "text-body-sm" "px-3" "py-2.5" "rounded"
                         "focus:outline-none" "focus:border-border-gold"]}]
        [:p {:id "import-github-url-hint"
             :class ["font-body" "text-body-sm" "text-text-muted"]}
         "Paste a public folder URL like https://github.com/<owner>/<repo>/tree/<ref>/<path>. Public repositories only; no sign-in is required."]]
       [:input {:id "import-package-name" :type "hidden" :name "package-name"}]]
      (import-error-list import-errors)
      [:div {:class ["flex" "items-center" "justify-end" "gap-2" "pt-1"]}
       [:button {:type "button"
                 :class ["px-4" "py-2" "rounded-lg" "border" "border-border-subtle"
                         "font-label" "text-label-md" "uppercase" "text-text-muted"]
                 :data-on:click "$importOpen = false"}
        "Cancel"]
       [:button {:type "submit"
                 :class ["px-5" "py-2.5" "rounded-lg" "bg-primary" "hover:text-on-primary-fixed"
                         "hover:bg-primary-fixed" "text-on-primary" "font-label" "text-label-md" "uppercase"]}
        "Check package"]]
      (import-package-name-script)]]))

(defn present
  [model]
  {:page-title "Learn Studio"
   :content
   [:div {:class ["flex" "flex-col" "gap-10" "w-full" "py-10"]
          :data-signals (charred/write-json-str {:publishId "" :deleteId ""
                                                 :publishKind "lesson" :deleteKind "lesson"
                                                 :publishTiming "immediate"
                                                 :importSource (if (#{"zip" "github"} (:import-source model))
                                                                 (:import-source model) "folder")
                                                 :importOpen (boolean (:import-open? model))})}
    [:header {:class ["flex" "flex-col" "gap-2"]}
     [:h1 {:class ["font-display" "text-display-lg" "font-bold"
                   "text-text-primary" "tracking-tight"]}
      "Learn Studio"]
     [:p {:class ["font-body" "text-body-md" "text-on-surface-variant" "max-w-3xl"]}
      "Create, edit and publish Lessons. Group them into Modules and build Curricula from Modules."]]
    (notice-banner (:notice model))
    (sub-nav)
    (lessons-section model)
    (modules-section model)
    (curricula-section model)
    (suggestions-section model)
    (publish-modal)
    (delete-modal)
    (import-modal model)]})
