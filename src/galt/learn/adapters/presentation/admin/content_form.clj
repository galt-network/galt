(ns galt.learn.adapters.presentation.admin.content-form
  (:require
    [charred.api :as charred]
    [clojure.string :as str]
    [galt.core.views.new-layout :refer [icon]]
    [galt.learn.adapters.presentation.admin.lesson-form :as lesson-form]))

(defn- badge
  [state]
  (when (= state :draft)
    [:span {:class ["px-2" "py-0.5" "rounded" "bg-surface-container-highest" "text-text-muted"
                    "font-label" "text-label-xs" "uppercase"]}
     "Draft"]))

(defn- move-button
  [id direction icon-name title]
  [:button {:type "submit" :name "move" :value (str id ":" direction)
            :title title
            :class ["p-1" "rounded" "text-text-muted" "hover:text-primary-fixed" "transition-colors"]}
   (icon ["text-[16px]"] icon-name)])

(defn- checklist
  [{:keys [kind items selected]}]
  (let [selected-set (set selected)
        selected? #(contains? selected-set (:id %))
        ordered (concat (keep (fn [id] (first (filter #(= id (:id %)) items))) selected)
                        (remove selected? items))
        [checked unchecked] ((juxt filter remove) selected? ordered)]
    [:div {:class ["flex" "flex-col" "gap-2"]}
     [:label {:class lesson-form/label-classes}
      [:span (if (= kind :module) "Lessons" "Modules")]
      [:span {:class ["text-text-muted" "text-label-xs" "normal-case"]}
       (str (count selected) " selected")]]
     [:input {:type "hidden" :name (if (= kind :module) "lesson-order" "module-order")
              :value (str/join "," selected)}]
     [:div {:class ["flex" "flex-col" "divide-y" "divide-border-subtle" "bg-surface-container-lowest"
                    "border" "border-border-subtle" "rounded" "max-h-80" "overflow-y-auto"]}
      (for [{:keys [id title publish-at]} checked]
        [:div {:class ["flex" "items-center" "gap-2" "p-2.5"]}
         [:label {:class ["flex" "items-center" "gap-2.5" "flex-1" "cursor-pointer"]}
          [:input {:type "checkbox" :name (if (= kind :module) "lesson-ids" "module-ids")
                   :value (str id) :checked true
                   :class ["accent-primary" "w-4" "h-4"]}]
          [:span {:class ["font-body" "text-body-sm" "font-semibold" "text-text-primary"]} title]
          (badge (if (nil? publish-at) :draft :published))]
         [:div {:class ["flex" "items-center" "gap-0.5"]}
          (move-button id "up" "arrow_upward" "Move up")
          (move-button id "down" "arrow_downward" "Move down")]])
      (for [{:keys [id title publish-at]} unchecked]
        [:label {:class ["flex" "items-center" "gap-2.5" "p-2.5" "cursor-pointer" "opacity-80"]}
         [:input {:type "checkbox" :name (if (= kind :module) "lesson-ids" "module-ids")
                  :value (str id) :class ["accent-primary" "w-4" "h-4"]}]
         [:span {:class ["font-body" "text-body-sm" "text-text-primary"]} title]
         (badge (if (nil? publish-at) :draft :published))])]]))

(defn present
  [{:keys [kind item errors saved? mode warnings import-token staged-media] :as model}]
  (let [module? (= kind :module)
        noun (if module? "Module" "Curriculum")
        title (str (if (= mode :new) "New " (str "Edit " noun ": ")) (if (= mode :new) noun (:title item)))
        path (if module? "/learn/admin/module" "/learn/admin/curriculum")
        thumbnail-url (or (when (and import-token (contains? staged-media :thumbnail))
                            (lesson-form/staged-file-url import-token (get staged-media :thumbnail)))
                          (:thumbnail-url item)
                          "")]
    [:div {:class ["flex" "flex-col" "gap-8" "w-full" "py-10" "max-w-[1040px]"]
           :data-signals (charred/write-json-str
                           (merge (lesson-form/topic-signals (:topics item))
                                  {:title (or (:title item) "")
                                   :slug (or (:slug item) "")
                                   :slugEdited false
                                   :slugStatus ""
                                   :summary (or (:summary item) "")
                                   :content (or (:content item) "")
                                   :thumbnailUrl thumbnail-url}))}
     [:div {:class ["flex" "flex-col" "gap-3"]}
      [:a {:class ["inline-flex" "items-center" "gap-2" "font-label" "text-label-sm"
                   "uppercase" "tracking-wider" "text-primary-fixed" "hover:text-primary"
                   "transition-colors"]
           :href "/learn/admin"}
       (icon ["text-[16px]"] "arrow_back")
       [:span "Back to Learn Studio"]]
      [:h1 {:class ["font-headline" "text-headline-lg" "font-bold" "text-text-primary"]} title]
      (when saved?
        [:p {:class ["p-3" "rounded" "bg-surface-container-high" "text-primary-fixed"
                     "font-body" "text-body-sm"]} "Saved."])]
     (lesson-form/warning-list warnings)
     (lesson-form/error-list errors)
     (lesson-form/thumbnail-upload-form)
     (lesson-form/discard-form import-token)
     [:form {:id "content-form" :method "POST" :enctype "multipart/form-data"
             :action (if (= mode :new) path (str path "/" (:id item)))
             :class ["flex" "flex-col" "gap-6" "bg-surface-container-low" "border" "border-border-gold/30"
                     "rounded-xl" "p-6" "lg:p-8"]}
      (when (= mode :edit)
        [:input {:type "hidden" :name "_method" :value "PUT"}])
      (when import-token
        [:input {:type "hidden" :name "import-token" :value import-token}])
      (lesson-form/field "Title"
                         [:input {:name "title" :value (or (:title item) "") :data-bind "title" :required true
                                  :data-on:input__debounce.300ms (str "@get('" path "/slug-check')")
                                  :class lesson-form/input-classes}])
      (lesson-form/field "Slug"
                         [:input {:id "content-slug" :name "slug" :value (or (:slug item) "")
                                  :data-bind "slug"
                                  :data-on:input__debounce.300ms
                                  (str "$slugEdited = true; @get('" path "/slug-check')")
                                  :class lesson-form/input-classes}])
      [:p {:id "slug-status"
           :class ["font-mono" "text-label-xs" "text-status-error" "min-h-4"]
           :data-text "$slugStatus"}]
      (lesson-form/field "Summary"
                         [:textarea {:name "summary" :data-bind "summary" :rows 3 :required true
                                     :class lesson-form/input-classes}
                          (or (:summary item) "")])
      (lesson-form/topics-field (:topics item))
      (lesson-form/field "Content (Markdown)"
                         [:textarea {:name "content" :data-bind "content" :rows 12
                                     :class (into lesson-form/input-classes ["font-mono" "text-[13.5px]"])}
                          (or (:content item) "")])
      (lesson-form/thumbnail-field thumbnail-url)
      (checklist (assoc model :kind kind))
      [:div {:class ["flex" "items-center" "justify-between" "gap-4" "pt-4"
                     "border-t" "border-border-subtle"]}
       (lesson-form/discard-control import-token)
       [:button {:type "submit" :class lesson-form/button-primary}
        (icon ["text-[16px]"] "save")
        [:span (str "Save " noun)]]]]]))
