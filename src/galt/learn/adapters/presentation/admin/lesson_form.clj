(ns galt.learn.adapters.presentation.admin.lesson-form
  (:require [clojure.string :as str]))

(def ^:private card-classes
  ["flex" "flex-col" "gap-6" "w-full" "p-6" "lg:p-8"
   "bg-surface-container-low" "border" "border-border-gold/30" "rounded-xl"])

(def ^:private label-classes
  ["font-label-sm" "text-label-sm" "uppercase" "tracking-wider" "text-on-surface-variant"])

(def ^:private input-classes
  ["w-full" "px-3" "py-2" "font-body-md" "text-body-md"
   "bg-surface-container-lowest" "border" "border-border-subtle"
   "focus:border-border-gold" "text-on-surface" "rounded" "focus:outline-none"])

(def ^:private primary-button-classes
  ["px-4" "py-2" "font-label-md" "text-label-md" "uppercase" "tracking-wider"
   "bg-primary" "hover:bg-primary-hover" "text-on-primary" "rounded-lg"])

(def ^:private secondary-button-classes
  ["px-4" "py-2" "font-label-md" "text-label-md" "uppercase" "tracking-wider"
   "bg-surface-container-high" "hover:bg-surface-container-highest"
   "border" "border-border-gold/30" "text-text-primary" "rounded-lg"])

(defn- field
  [label control]
  [:label {:class ["flex" "flex-col" "gap-2"]}
   [:span {:class label-classes} label]
   control])

(defn- error-list
  [messages]
  (when (seq messages)
    [:ul {:class ["flex" "flex-col" "gap-1" "p-3" "font-body-sm" "text-body-sm" "text-status-error"
                  "bg-error-container" "border" "border-status-error" "rounded"]}
     (for [message messages]
       [:li message])]))

(defn present
  [{:keys [lesson errors root-url mode saved?]}]
  (let [editing? (= :edit mode)
        action (if editing?
                 (str "/learn/admin/lesson/" (:id lesson))
                 "/learn/admin/lesson")]
    {:page-title (if editing? "Edit Lesson" "New Lesson")
     :content
     [:div {:class ["flex" "flex-col" "gap-6" "w-full" "max-w-[1040px]" "py-10"]}
      [:header {:class ["flex" "flex-col" "gap-2"]}
       [:a {:class ["font-label-sm" "text-label-sm" "uppercase" "tracking-wider"
                    "text-primary-fixed" "hover:text-primary"]
            :href "/learn/admin"}
        "Back to Learn Studio"]
       [:h1 {:class ["font-headline-lg" "text-headline-lg" "font-bold" "text-text-primary"]}
        (if editing? (str "Edit Lesson: " (:title lesson)) "New Lesson")]]
      (when saved?
        [:p {:class ["px-4" "py-3" "font-body-sm" "text-body-sm" "text-primary-fixed"
                     "bg-surface-container" "border" "border-border-gold/30" "rounded-lg"]}
         "Saved"])
      [:form {:class card-classes :method "POST" :action action}
       (when editing?
         [:input {:type "hidden" :name "_method" :value "PUT"}])
       (error-list errors)
       (field "Title"
              [:input {:class input-classes :type "text" :name "title" :required true
                       :maxlength 120 :value (or (:title lesson) "")}])
       (field "Slug"
              [:div {:class ["flex" "items-center" "gap-2" "px-3" "py-2"
                             "bg-surface-container-lowest" "border" "border-border-subtle" "rounded"]}
               [:span {:class ["font-body-sm" "text-body-sm" "text-text-muted"]}
                (str root-url "/learn/")]
               [:input {:class ["w-full" "font-body-sm" "text-body-sm" "bg-transparent"
                                "text-primary-fixed" "focus:outline-none"]
                        :type "text" :name "slug" :maxlength 80
                        :placeholder "generated from the title when empty"
                        :value (or (:slug lesson) "")}]])
       (field "Summary"
              [:textarea {:class input-classes :name "summary" :rows 3 :maxlength 320}
               (or (:summary lesson) "")])
       (field "Topics (comma separated)"
              [:input {:class input-classes :type "text" :name "topics"
                       :placeholder "Sound Money, Praxeology"
                       :value (str/join ", " (:topics lesson))}])
       (field "Content (Markdown)"
              [:textarea {:class (into input-classes ["font-mono" "text-[13.5px]" "min-h-[220px]"])
                          :name "content" :rows 12}
               (or (:content lesson) "")])
       (field "Reward (OBJ)"
              [:input {:class input-classes :type "number" :name "reward-obj" :min 0 :step 1
                       :value (or (:reward-obj lesson) 0)}])
       [:div {:class ["flex" "items-center" "justify-end" "gap-3"]}
        [:a {:class secondary-button-classes :href "/learn/admin"} "Discard"]
        [:button {:class primary-button-classes :type "submit"} "Save"]]]]}))
