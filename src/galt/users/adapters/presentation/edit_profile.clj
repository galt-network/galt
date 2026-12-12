(ns galt.users.adapters.presentation.edit-profile
  "The full Tailwind Profile editor: avatar, Name, Handle, Markdown Description,
  the shared Location picker and Cancel/Save Profile actions."
  (:require
   [cheshire.core :as json]
   [clojure.string :as str]
   [galt.core.adapters.presentation-helpers :as presentation-helpers]
   [galt.core.views.datastar-helpers :refer [d*-backend-action js-literal js-regex]]
   [galt.core.views.new-layout :as layout]
   [galt.locations.adapters.picker :as location-picker]
   [galt.users.domain.profile :as profile]))

(def ^:private page-classes
  ["max-w-4xl" "mx-auto" "pt-4" "pb-6" "md:py-6" "space-y-6"])

(def ^:private card-classes
  ["rounded-xl" "bg-surface-container-low" "border" "border-border" "p-5" "sm:p-8"])

(def ^:private label-classes
  ["block" "font-label" "text-label-sm" "uppercase" "tracking-wider" "text-on-surface-variant"])

(def ^:private input-classes
  ["w-full" "px-3.5" "py-2.5" "rounded-lg" "bg-surface-container-lowest"
   "border" "border-border-subtle" "focus:border-primary" "focus:outline-none"
   "focus-visible:ring-2" "focus-visible:ring-primary"
   "font-body" "text-body-md" "text-on-surface" "placeholder:text-text-muted"
   "transition-colors"])

(def ^:private error-classes
  ["flex" "items-center" "gap-1.5" "font-label" "text-label-xs" "text-status-error"])

(def ^:private name-validation
  (str "$nameError = $name.trim().length < 3"
       " ? 'Name must be at least 3 characters.'"
       " : ($name.trim().length > 42"
       " ? 'Name must be 42 characters or fewer.' : '')"))

(defn- handle-validation
  []
  (str "$handleError = /^[A-Za-z][A-Za-z0-9_]{2,15}$/.test($handle.trim())"
       " ? '' : " (js-literal profile/handle-format-error) "; "
       (d*-backend-action "/users/me/handle-check" :get {}
                          {:filter-signals {:include (js-regex "/^handle$/")}})))

(defn- field-error
  [field signal-name error]
  [:p {:id (str field "-error")
       :role "alert"
       :class (cond-> error-classes (not error) (conj "hidden"))
       :data-class:hidden (str "!$" signal-name)}
   (layout/icon ["text-[15px]" "shrink-0"] "error")
   [:span {:data-text (str "$" signal-name)} (or error "")]])

(defn- page-head
  [{:keys [admin? profile-url]}]
  [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-3"]}
   [:div {:class ["space-y-1"]}
    [:a {:href profile-url
         :class ["inline-flex" "items-center" "gap-1.5" "font-label" "text-label-xs"
                 "uppercase" "tracking-wider" "text-on-surface-variant"
                 "hover:text-primary-fixed" "transition-colors"]}
     (layout/icon ["text-[16px]"] "arrow_back")
     [:span "Back to Profile"]]
    [:h1 {:class ["font-headline" "text-headline-md" "sm:text-headline-lg" "text-text-primary"]}
     "Edit Profile"]]
   (when admin?
     [:span {:class ["inline-flex" "items-center" "gap-1.5" "px-3" "py-1" "rounded-full"
                     "bg-primary-container" "border" "border-border-gold"
                     "text-on-primary-container" "font-label" "text-label-xs"
                     "uppercase" "tracking-wider"]}
      "Role: Admin"])])

(defn- avatar-field
  [{:keys [avatar avatar-value]}]
  [:div {:class ["flex" "flex-col" "sm:flex-row" "sm:items-center" "gap-5"]}
   [:div {:class ["relative" "w-24" "h-24" "rounded-full" "overflow-hidden"
                  "border-2" "border-border-gold" "bg-surface-container" "shrink-0"]}
    [:img {:id "avatar-preview"
           :class ["w-full" "h-full" "object-cover"]
           :src avatar
           :alt "Avatar preview"
           :data-attr:src (str "$avatarUrl || "
                               (js-literal presentation-helpers/default-user-avatar))}]]
   [:div {:class ["flex" "flex-col" "gap-2"]}
    [:span {:class label-classes} "Avatar"]
    [:div {:class ["flex" "flex-wrap" "items-center" "gap-2"]}
     [:label {:class ["inline-flex" "items-center" "gap-2" "px-4" "py-2" "rounded-lg"
                      "bg-surface-container-high" "hover:bg-surface-container-highest"
                      "border" "border-border" "text-text-primary" "font-label"
                      "text-label-xs" "uppercase" "tracking-wider" "cursor-pointer"
                      "transition-colors"]}
      (layout/icon ["text-[16px]" "text-primary-fixed"] "upload")
      [:span "Upload New Avatar"]
      [:input {:id "avatar-input"
               :type "file"
               :name "uploaded-file"
               :accept "image/jpeg,image/png"
               :class ["sr-only"]
               :data-bind "files"
               :data-on:change (str "$files && @post('/files?module=avatar&as=avatarUrl', "
                                    "{contentType: 'form'})")}]]
     [:button {:type "button"
               :class ["inline-flex" "items-center" "justify-center" "gap-2" "px-4" "py-2"
                       "rounded-lg" "bg-surface-container hover:bg-surface-container-high"
                       "border" "border-border-subtle" "text-text-muted"
                       "hover:text-status-error" "font-label" "text-label-xs" "uppercase"
                       "tracking-wider" "transition-colors" "cursor-pointer"]
               :data-on:click (str "$avatarUrl = ''; "
                                   "const inp = document.getElementById('avatar-input'); "
                                   "if (inp) inp.value = ''")}
      (layout/icon ["text-[16px]"] "delete")
      [:span "Remove"]]]
    [:input {:type "hidden" :name "uploaded-url" :value avatar-value
             :data-bind "avatarUrl"}]]])

(defn- name-field
  [name error]
  [:div {:class ["space-y-1.5"]}
   [:div {:class ["flex" "items-center" "justify-between" "gap-2"]}
    [:label {:class label-classes :for "user-name"} "Name"]
    [:span {:id "name-counter"
            :class ["font-label" "text-label-xs" "tabular-nums"]
            :data-class:text-text-muted "!$nameError"
            :data-class:text-status-error "$nameError"
            :data-text "`${$name.trim().length} / 42`"}
     (str (count (str/trim (or name ""))) " / 42")]]
   [:input (cond-> {:id "user-name"
                    :type "text"
                    :name "user-name"
                    :value name
                    :required true
                    :aria-describedby "name-error"
                    :class (cond-> input-classes error (conj "border-status-error"))
                    :data-bind "name"
                    :data-on:input name-validation
                    :data-attr:aria-invalid "$nameError ? 'true' : 'false'"
                    :data-class:border-status-error "$nameError"}
             error (assoc :aria-invalid "true"))]
   (field-error "name" "nameError" error)])

(defn- handle-field
  [handle error]
  (let [wrapper-classes
        (cond-> ["flex" "items-center" "gap-1.5" "px-3.5" "py-2.5" "rounded-lg"
                 "bg-surface-container-lowest" "border" "border-border-subtle"
                 "focus-within:border-primary" "transition-colors"]
          error (conj "border-status-error" "focus-within:border-status-error"))]
    [:div {:class ["space-y-1.5"]}
     [:label {:class label-classes :for "user-handle"} "Handle"]
     [:div {:class wrapper-classes
            :data-class:border-status-error "$handleError"}
      [:span {:class ["font-label" "text-label-sm" "text-secondary"]} "@"]
      [:input (cond-> {:id "user-handle"
                       :type "text"
                       :name "user-handle"
                       :value handle
                       :required true
                       :aria-describedby "handle-error"
                       :class ["w-full" "bg-transparent" "border-0" "p-0"
                               "font-label" "text-label-sm" "text-on-surface"
                               "focus:outline-none" "focus-visible:ring-2"
                               "focus-visible:ring-primary"]
                       :data-bind "handle"
                       :data-on:input__debounce.400ms (handle-validation)
                       :data-on:blur (handle-validation)
                       :data-attr:aria-invalid "$handleError ? 'true' : 'false'"
                       :data-class:text-status-error "$handleError"}
                error (assoc :aria-invalid "true"))]]
     (field-error "handle" "handleError" error)]))

(defn- identity-fields
  [{:keys [name handle avatar avatar-value errors]}]
  [:section {:class (into card-classes ["relative" "z-20" "space-y-5"])}
   (avatar-field {:avatar avatar :avatar-value avatar-value})
   [:div {:class ["grid" "grid-cols-1" "sm:grid-cols-2" "gap-4" "pt-4"
                  "border-t" "border-border-subtle"]}
    (name-field name (first (:name errors)))
    (handle-field handle (first (:handle errors)))]])

(defn- description-field
  [description]
  [:section {:class (into card-classes ["relative" "z-10" "space-y-2"])}
   [:div {:class ["flex" "items-center" "justify-between" "gap-2"]}
    [:label {:class label-classes :for "user-description"} "Description"]
    [:span {:class ["font-label" "text-label-xs" "text-secondary" "uppercase"]}
     "Markdown"]]
   [:textarea {:id "user-description"
               :name "user-description"
               :rows 6
               :class ["w-full" "px-3.5" "py-2.5" "rounded-lg" "bg-surface-container-lowest"
                       "border" "border-border-subtle" "focus:border-primary"
                       "focus:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"
                       "font-label" "text-label-sm" "text-on-surface" "leading-relaxed"]
               :data-bind "description"}
    description]])

(defn- location-section
  [{:keys [countries location-values]}]
  [:section {:class (into card-classes ["relative" "z-10"])}
   (location-picker/location-picker
    {:countries countries
     :values location-values
     :heading "Location"
     :privacy-notice "Your location is shown with your name on the Connect map."
     :map-id "profile-edit-map"
     :map-height-classes ["h-64"]})])

(defn- form-error
  [errors]
  (when-let [message (first (:user errors))]
    [:div {:role "alert"
           :class ["flex" "items-start" "gap-2.5" "rounded-lg" "border"
                   "border-status-error/40" "bg-surface-container-low" "px-4" "py-3"
                   "text-status-error"]}
     (layout/icon ["text-[18px]" "shrink-0" "mt-0.5"] "error")
     [:p {:class ["font-body" "text-body-sm"]} message]]))

(defn- actions
  [{:keys [profile-url]}]
  [:div {:class ["flex" "flex-col-reverse" "sm:flex-row" "items-stretch" "sm:items-center"
                 "justify-between" "gap-3"]}
   [:a {:href profile-url
        :class (conj layout/secondary-button-classes "text-center")}
    "Cancel"]
   [:button {:type "submit"
             :class (conj layout/primary-button-classes "cursor-pointer")}
    (layout/icon ["text-[18px]"] "save")
    [:span "Save Profile"]]])

(defn- initial-signals
  [{:keys [name handle description avatar-value errors location-values]}]
  (merge {:name (or name "")
          :handle (or handle "")
          :description (or description "")
          :avatarUrl (or avatar-value "")
          :nameError (or (first (:name errors)) "")
          :handleError (or (first (:handle errors)) "")
          :files []}
         (location-picker/initial-signals location-values)))

(defn present
  [{:keys [action-url errors] :as model}]
  [:div {:class page-classes}
   (page-head model)
   [:form {:id "edit-profile-form"
           :method "POST"
           :action action-url
           :enctype "multipart/form-data"
           :class ["space-y-6"]
           :data-signals (json/generate-string (initial-signals model))
           :onkeydown (str "if (event.keyCode === 13 && event.target.type !== 'textarea') "
                           "{ event.preventDefault(); }")}
    [:input {:type "hidden" :name "_method" :value "PUT"}]
    (form-error errors)
    (identity-fields model)
    (description-field (:description model))
    (location-section model)
    (actions model)]])
