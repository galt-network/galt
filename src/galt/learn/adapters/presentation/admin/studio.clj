(ns galt.learn.adapters.presentation.admin.studio)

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

(defn- section
  [{:keys [id title intro action empty]}]
  [:section {:id id :class ["flex" "flex-col" "gap-4"]}
   [:div {:class ["flex" "flex-col" "gap-1"]}
    [:div {:class ["flex" "flex-col" "gap-3" "md:flex-row" "md:items-start" "md:justify-between"]}
     [:div {:class ["flex" "flex-col" "gap-1"]}
      [:h2 {:class ["font-headline-lg" "text-headline-lg" "font-bold" "text-text-primary"]} title]
      [:p {:class ["font-body-md" "text-body-md" "text-on-surface-variant"]} intro]]
     (when action
       [:a {:class ["inline-flex" "items-center" "gap-2" "px-4" "py-2"
                    "font-label-md" "text-label-md" "uppercase" "tracking-wider"
                    "bg-primary" "hover:bg-primary-hover" "text-on-primary" "rounded-lg"]
            :href (:href action)}
        (:label action)])]
   [:div {:class ["flex" "items-center" "justify-center" "p-10"
                  "bg-surface-container-lowest" "border" "border-border-subtle" "rounded-lg"]}
    [:p {:class ["font-body-md" "text-body-md" "text-text-muted"]} empty]]]])

(defn present
  []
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
    (map section sections)]})
