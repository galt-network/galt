(ns galt.groups.adapters.presentation.group-form
  "The shared Tailwind Group form used by Create Group and Edit Group."
  (:require
   [cheshire.core :as json]
   [clojure.string :as str]
   [galt.core.views.datastar-helpers :refer [js-literal]]
   [galt.core.views.new-layout :as layout]
   [galt.groups.adapters.presentation :as group-presentation]
   [galt.groups.domain.entities.group :as group]
   [galt.locations.adapters.picker :as location-picker]))

(def ^:private upload-form-id "group-avatar-upload-form")

(def ^:private page-classes
  ["max-w-4xl" "mx-auto" "pt-4" "pb-6" "space-y-6" "md:py-6"])

(def ^:private identity-card-classes
  ["relative" "z-20" "p-5" "space-y-5" "bg-surface-container-low"
   "border-border" "rounded-xl" "border" "sm:p-8"])

(def ^:private description-card-classes
  ["relative" "z-10" "p-5" "space-y-2" "bg-surface-container-low"
   "border-border" "rounded-xl" "border" "sm:p-8"])

(def ^:private location-card-classes
  ["relative" "z-10" "p-5" "bg-surface-container-low" "border-border"
   "rounded-xl" "border" "sm:p-8"])

(def ^:private label-classes
  ["block" "font-label" "text-label-sm" "uppercase" "tracking-wider"
   "text-on-surface-variant"])

(def ^:private input-classes
  ["w-full" "px-3.5" "py-2.5" "font-body" "text-body-md"
   "bg-surface-container-lowest" "border-border-subtle" "text-on-surface"
   "placeholder:text-text-muted" "rounded-lg" "border" "transition-colors"
   "focus:border-primary" "focus:outline-none" "focus-visible:ring-2"
   "focus-visible:ring-primary"])

(def ^:private textarea-classes
  ["w-full" "px-3.5" "py-2.5" "font-label" "text-label-sm" "resize-y"
   "leading-relaxed" "bg-surface-container-lowest" "border-border-subtle"
   "text-on-surface" "placeholder:text-text-muted" "rounded-lg" "border"
   "transition-colors" "focus:border-primary" "focus:outline-none"
   "focus-visible:ring-2" "focus-visible:ring-primary"])

(def ^:private error-classes
  ["flex" "items-center" "gap-1.5" "font-label" "text-label-xs"
   "text-status-error"])

(def ^:private secondary-button-classes
  ["inline-flex" "items-center" "justify-center" "gap-2" "px-5" "py-2.5"
   "font-label" "text-label-md" "uppercase" "tracking-wider"
   "bg-surface-container-high" "border-border" "text-text-primary"
   "rounded-lg" "border" "transition-colors"
   "hover:bg-surface-container-highest"])

(def ^:private primary-button-classes
  ["inline-flex" "items-center" "justify-center" "gap-2" "px-6" "py-2.5"
   "font-label" "text-label-md" "uppercase" "tracking-wider"
   "bg-primary" "text-on-primary" "rounded-lg" "transition-colors"
   "hover:bg-primary-fixed" "cursor-pointer"])

(def ^:private owner-pill-classes
  ["inline-flex" "items-center" "gap-1.5" "px-3" "py-1"
   "font-label" "text-label-xs" "uppercase" "tracking-wider"
   "bg-primary-container" "border-border-gold" "text-on-primary-container"
   "rounded-full" "border"])

(def ^:private deleted-pill-classes
  ["inline-flex" "items-center" "gap-1.5" "px-3" "py-1"
   "font-label" "text-label-xs" "uppercase" "tracking-wider"
   "bg-surface-container" "border-status-error/40" "text-status-error"
   "rounded-full" "border"])

(def ^:private destructive-button-classes
  ["inline-flex" "items-center" "justify-center" "gap-2" "px-5" "py-2.5"
   "font-label" "text-label-md" "uppercase" "tracking-wider"
   "bg-surface-container-high" "border-status-error/40" "text-status-error"
   "rounded-lg" "border" "transition-colors"
   "hover:bg-surface-container-highest" "cursor-pointer"])

(def ^:private name-validation
  (str "$nameError = $name.trim().length < " group/name-min-length
       " ? " (js-literal group/name-length-error)
       " : ($name.trim().length > " group/name-max-length
       " ? " (js-literal group/name-length-error) " : '')"))

(defn- field-error
  [id signal-name error]
  [:p {:id id
       :role "alert"
       :class (if error error-classes (into ["hidden"] error-classes))
       :data-class:hidden (str "!$" signal-name)}
   (layout/icon ["shrink-0" "text-[15px]"] "error")
   [:span {:data-text (str "$" signal-name)} (or error "")]])

(defn- page-head
  [{:keys [mode deleted? page-title back-href back-label]}]
  [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-3"]}
   [:div {:class ["space-y-1"]}
    [:a {:href back-href
         :class ["inline-flex" "items-center" "gap-1.5" "font-label" "text-label-xs"
                 "uppercase" "tracking-wider" "text-on-surface-variant"
                 "transition-colors" "hover:text-primary-fixed"]}
     (layout/icon ["text-base"] "arrow_back")
     [:span back-label]]
    [:h1 {:class ["font-headline" "text-headline-md" "text-text-primary"
                  "sm:text-headline-lg"]}
     page-title]]
   [:div {:class ["flex" "flex-wrap" "items-center" "gap-2"]}
    (when deleted?
      [:span {:id "group-deleted-badge" :class deleted-pill-classes}
       "Group deleted"])
    (when (= :edit mode)
      [:span {:class owner-pill-classes} "Owner: Founder"])]])

(defn- form-errors
  [errors]
  (when-let [messages (seq (:form errors))]
    [:div {:role "alert"
           :class ["flex" "items-start" "gap-2.5" "px-4" "py-3"
                   "font-body" "text-body-sm"
                   "bg-surface-container-low" "border-status-error/40"
                   "text-status-error" "rounded-lg" "border"]}
     (layout/icon ["shrink-0" "mt-0.5" "text-lg"] "error")
     [:div {:class ["font-body" "text-body-sm" "space-y-0.5"]}
      (for [message messages]
        [:p message])]]))

(defn- avatar-field
  [{:keys [avatar-url avatar-value]}]
  [:div {:class ["flex" "flex-col" "gap-5" "sm:flex-row" "sm:items-center"]}
   [:div {:class ["relative" "w-32" "h-32" "mx-auto" "shrink-0" "overflow-hidden"
                  "border-border-gold" "bg-surface-container" "rounded-2xl"
                  "border-2" "sm:w-36" "sm:h-36" "sm:mx-0"]}
    [:img {:id "group-avatar-preview"
           :class ["w-full" "h-full" "object-cover"]
           :src avatar-url
           :alt "Group avatar preview"
           :data-attr:src (str "$groupAvatarUrl || "
                               (json/generate-string group-presentation/default-group-avatar))}]]
   [:div {:class ["space-y-2" "text-center" "sm:text-left"]}
    [:span {:class label-classes} "Group Avatar"]
    [:label {:class ["inline-flex" "items-center" "gap-2" "px-4" "py-2"
                     "font-label" "text-label-xs" "uppercase" "tracking-wider"
                     "bg-surface-container-high" "border-border" "text-text-primary"
                     "rounded-lg" "border" "transition-colors"
                     "hover:bg-surface-container-highest" "cursor-pointer"]}
     (layout/icon ["text-base" "text-primary-fixed"] "upload")
     [:span "Upload New Avatar"]
     [:input {:id "group-avatar-input"
              :type "file"
              :name "uploaded-file"
              :form upload-form-id
              :accept "image/*"
              :data-indicator:avatar-uploading ""
              :data-on:change (str "el.files && el.files.length && @post('/files?module=groups&as=groupAvatarUrl', "
                                   "{contentType: 'form', selector: '#" upload-form-id "'})")
              :class ["sr-only"]}]]
    [:p {:class ["font-label" "text-label-xs" "text-text-muted"]
         :data-show "$avatarUploading"}
     "Uploading avatar..."]
    [:input {:type "hidden"
             :name "uploaded-url"
             :value avatar-value
             :data-attr:value "$groupAvatarUrl"}]]])

(defn- name-field
  [{:keys [values errors]}]
  (let [name (or (get-in values [:name]) "")
        error (first (:name errors))]
    [:div {:class ["pt-4" "border-t" "border-border-subtle" "space-y-2"]}
     [:div {:class ["flex" "items-center" "justify-between" "gap-2"]}
      [:label {:for "group-name" :class label-classes} "Group Name"]
      [:span {:id "group-name-counter"
              :class ["font-label" "text-label-xs" "tabular-nums"]
              :data-class:text-text-muted "!$nameError"
              :data-class:text-status-error "$nameError"
              :data-text (str "`${$name.trim().length} / " group/name-max-length "`")}
       (str (count (str/trim name)) " / " group/name-max-length)]]
     [:input (cond-> {:id "group-name"
                      :type "text"
                      :name "group-name"
                      :value name
                      :required true
                      :placeholder "e.g., Austin Bitcoin & Liberty Circle"
                      :aria-describedby "group-name-error"
                      :class (cond-> input-classes error (conj "border-status-error"))
                      :data-bind "name"
                      :data-on:input name-validation
                      :data-attr:aria-invalid "$nameError ? 'true' : 'false'"
                      :data-class:border-status-error "$nameError"}
               error (assoc :aria-invalid "true"))]
     (field-error "group-name-error" "nameError" error)]))

(defn- identity-card
  [{:keys [avatar-url values] :as model}]
  [:section {:class identity-card-classes}
   (avatar-field {:avatar-url avatar-url
                  :avatar-value (:avatar-value values)})
   (name-field model)])

(defn- description-card
  [{:keys [values errors]}]
  [:section {:class description-card-classes}
   [:div {:class ["flex" "items-center" "justify-between" "gap-2"]}
    [:label {:for "group-description" :class label-classes} "Description"]
    [:span {:class ["font-label" "text-label-xs" "uppercase" "text-secondary"]}
     "Markdown"]]
   [:textarea {:id "group-description"
               :name "group-description"
               :rows 6
               :placeholder "Describe what the Group is for, its rules, and what Members can expect..."
               :class textarea-classes
               :data-bind "description"}
    (or (:description values) "")]
   (field-error "group-description-error" "descriptionError"
                (first (:description errors)))])

(defn- location-card
  [{:keys [countries values]}]
  [:section {:class location-card-classes}
   (location-picker/location-picker
    {:countries countries
     :values values
     :heading "Location"
     :map-id "group-edit-map"
     :map-height-classes ["h-64"]})])

(defn- actions-left
  [{:keys [mode deleted? founder?]}]
  (when (and (= :edit mode) founder?)
    (if deleted?
      [:button {:type "submit"
                :form "reestablish-group-form"
                :class primary-button-classes}
       (layout/icon ["text-lg"] "restart_alt")
       [:span "Reestablish the group"]]
      [:button {:type "button"
                :data-on:click "$deleteModalOpen = true"
                :class destructive-button-classes}
       (layout/icon ["text-lg"] "delete")
       [:span "Delete Group"]])))

(defn- actions
  [{:keys [back-href submit-label] :as model}]
  [:div {:class ["flex" "flex-col-reverse" "items-stretch" "justify-between"
                 "gap-3" "sm:flex-row" "sm:items-center"]}
   [:div {:class ["flex" "flex-col" "items-stretch" "gap-3" "sm:flex-row"
                  "sm:items-center" "sm:ml-auto"]
          :data-slot "group-form-actions"}
    [:div {:class ["flex" "items-center" "gap-3"] :data-slot "group-form-actions-left"}
     (actions-left model)]
    [:a {:href back-href :class (conj secondary-button-classes "text-center")}
     "Cancel"]
    [:button {:type "submit" :class primary-button-classes}
     (layout/icon ["text-lg"] "save")
     [:span submit-label]]]])

(defn- delete-modal
  [{:keys [group-name delete-action-url]}]
  [:dialog {:id "delete-group-modal"
            :aria-labelledby "delete-group-modal-title"
            :class ["m-auto" "w-[calc(100%-2rem)]" "max-w-md" "p-0"
                    "text-text-primary" "border-border-gold/40"
                    "bg-surface-container-low" "rounded-xl" "border" "shadow-2xl"
                    "backdrop:bg-canvas-base/80" "backdrop:backdrop-blur-md"]
            :data-effect "$deleteModalOpen ? (el.open || el.showModal()) : (el.open && el.close())"
            :data-on:close "$deleteModalOpen = false"
            :data-on:click "evt.target === el && ($deleteModalOpen = false)"}
   [:div {:class ["p-5" "sm:p-6" "space-y-5"]}
    [:div {:class ["flex" "items-center" "justify-between" "gap-3"]}
     [:div {:class ["flex" "items-center" "gap-2"]}
      (layout/icon ["text-xl" "text-status-error"] "delete")
      [:h3 {:id "delete-group-modal-title"
            :class ["font-headline" "text-headline-sm" "text-text-primary"]}
       "Delete Group"]]
     [:button {:type "button"
               :aria-label "Close"
               :data-on:click "$deleteModalOpen = false"
               :class ["p-1" "text-text-muted" "rounded" "hover:text-text-primary"
                       "transition-colors" "hover:bg-surface-container-high" "cursor-pointer"]}
      (layout/icon ["text-xl"] "close")]]
    [:p {:class ["font-body" "text-body-md" "text-on-surface-variant"]}
     (str "Are you sure you want to delete the group " group-name)]
    [:div {:class ["flex" "flex-col-reverse" "gap-2.5" "sm:flex-row"
                   "sm:justify-end"]}
     [:button {:type "button"
               :data-on:click "$deleteModalOpen = false"
               :class (conj secondary-button-classes "text-center")}
      "Cancel"]
     [:form {:method "POST" :action delete-action-url}
      [:button {:type "submit" :class destructive-button-classes}
       (layout/icon ["text-lg"] "delete")
       [:span "Delete Group"]]]]]])

(defn- reestablish-form
  [{:keys [mode deleted? founder? reestablish-action-url]}]
  (when (and (= :edit mode) founder? deleted?)
    [:form {:id "reestablish-group-form"
            :method "POST"
            :action reestablish-action-url}]))

(defn- initial-signals
  [{:keys [values errors]}]
  (merge {:name (or (:name values) "")
          :description (or (:description values) "")
          :groupAvatarUrl (or (:avatar-value values) "")
          :nameError (or (first (:name errors)) "")
          :deleteModalOpen false
          :files []}
         (location-picker/initial-signals values)))

(defn present
  [{:keys [action-url http-method] :as model}]
  [:div {:class page-classes}
   (page-head model)
   [:form {:id "group-form"
           :method "POST"
           :action action-url
           :enctype "multipart/form-data"
           :novalidate true
           :class ["space-y-6"]
           :data-signals (json/generate-string (initial-signals model))
           :onkeydown (str "if (event.keyCode === 13 && event.target.type !== 'textarea') "
                           "{ event.preventDefault(); }")}
    (when (= "PUT" http-method)
      [:input {:type "hidden" :name "_method" :value "PUT"}])
    (form-errors (:errors model))
    (identity-card model)
    (description-card model)
    (location-card model)
    (actions model)]
   [:form {:id upload-form-id
           :method "post"
           :enctype "multipart/form-data"}]
   (when (and (= :edit (:mode model)) (:founder? model) (not (:deleted? model)))
     (delete-modal model))
   (reestablish-form model)])
