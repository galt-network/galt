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
   [galt.shared.translation :as translation]))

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

(defn- name-validation
  [t]
  (str "$nameError = $name.trim().length < 3"
       " ? " (js-literal (t :users/err-name-min))
       " : ($name.trim().length > 42"
       " ? " (js-literal (t :users/err-name-max)) " : '')"))

(defn- handle-validation
  [t]
  (str "$handleError = /^[A-Za-z][A-Za-z0-9_]{2,15}$/.test($handle.trim())"
       " ? '' : " (js-literal (t :users/err-handle-format)) "; "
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
  [t {:keys [admin? profile-url]}]
  [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-3"]}
   [:div {:class ["space-y-1"]}
    [:a {:href profile-url
         :class ["inline-flex" "items-center" "gap-1.5" "font-label" "text-label-xs"
                 "uppercase" "tracking-wider" "text-on-surface-variant"
                 "hover:text-primary-fixed" "transition-colors"]}
     (layout/icon ["text-[16px]"] "arrow_back")
     [:span (t :users/back-to-profile)]]
    [:h1 {:class ["font-headline" "text-headline-md" "sm:text-headline-lg" "text-text-primary"]}
     (t :users/edit-profile)]]
   (when admin?
     [:span {:class ["inline-flex" "items-center" "gap-1.5" "px-3" "py-1" "rounded-full"
                     "bg-primary-container" "border" "border-border-gold"
                     "text-on-primary-container" "font-label" "text-label-xs"
                     "uppercase" "tracking-wider"]}
      (t :users/role-admin)])])

(defn- avatar-field
  [t {:keys [avatar avatar-value]}]
  [:div {:class ["flex" "flex-col" "sm:flex-row" "sm:items-center" "gap-5"]}
   [:div {:class ["relative" "w-24" "h-24" "rounded-full" "overflow-hidden"
                  "border-2" "border-border-gold" "bg-surface-container" "shrink-0"]}
    [:img {:id "avatar-preview"
           :class ["w-full" "h-full" "object-cover"]
           :src avatar
           :alt (t :users/avatar-preview)
           :data-attr:src (str "$avatarUrl || "
                               (js-literal presentation-helpers/default-user-avatar))}]]
   [:div {:class ["flex" "flex-col" "gap-2"]}
    [:span {:class label-classes} (t :users/avatar)]
    [:div {:class ["flex" "flex-wrap" "items-center" "gap-2"]}
     [:label {:class ["inline-flex" "items-center" "gap-2" "px-4" "py-2" "rounded-lg"
                      "bg-surface-container-high" "hover:bg-surface-container-highest"
                      "border" "border-border" "text-text-primary" "font-label"
                      "text-label-xs" "uppercase" "tracking-wider" "cursor-pointer"
                      "transition-colors"]}
      (layout/icon ["text-[16px]" "text-primary-fixed"] "upload")
      [:span (t :users/upload-new-avatar)]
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
      [:span (t :users/remove)]]]
    [:input {:type "hidden" :name "uploaded-url" :value avatar-value
             :data-bind "avatarUrl"}]]])

(defn- name-field
  [t name error]
  [:div {:class ["space-y-1.5"]}
   [:div {:class ["flex" "items-center" "justify-between" "gap-2"]}
    [:label {:class label-classes :for "user-name"} (t :users/name)]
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
                    :data-on:input (name-validation t)
                    :data-attr:aria-invalid "$nameError ? 'true' : 'false'"
                    :data-class:border-status-error "$nameError"}
             error (assoc :aria-invalid "true"))]
   (field-error "name" "nameError" error)])

(defn- handle-field
  [t handle error]
  (let [wrapper-classes
        (cond-> ["flex" "items-center" "gap-1.5" "px-3.5" "py-2.5" "rounded-lg"
                 "bg-surface-container-lowest" "border" "border-border-subtle"
                 "focus-within:border-primary" "transition-colors"]
          error (conj "border-status-error" "focus-within:border-status-error"))]
    [:div {:class ["space-y-1.5"]}
     [:label {:class label-classes :for "user-handle"} (t :users/handle)]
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
                       :data-on:input__debounce.400ms (handle-validation t)
                       :data-on:blur (handle-validation t)
                       :data-attr:aria-invalid "$handleError ? 'true' : 'false'"
                       :data-class:text-status-error "$handleError"}
                error (assoc :aria-invalid "true"))]]
     (field-error "handle" "handleError" error)]))

(defn- identity-fields
  [t {:keys [name handle avatar avatar-value errors]}]
  [:section {:class (into card-classes ["relative" "z-20" "space-y-5"])}
   (avatar-field t {:avatar avatar :avatar-value avatar-value})
   [:div {:class ["grid" "grid-cols-1" "sm:grid-cols-2" "gap-4" "pt-4"
                  "border-t" "border-border-subtle"]}
    (name-field t name (first (:name errors)))
    (handle-field t handle (first (:handle errors)))]])

(defn- description-field
  [t description]
  [:section {:class (into card-classes ["relative" "z-10" "space-y-2"])}
   [:div {:class ["flex" "items-center" "justify-between" "gap-2"]}
    [:label {:class label-classes :for "user-description"} (t :users/description)]
    [:span {:class ["font-label" "text-label-xs" "text-secondary" "uppercase"]}
     (t :users/markdown)]]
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
  [t {:keys [countries location-values translator locale]}]
  [:section {:class (into card-classes ["relative" "z-10"])}
   (location-picker/location-picker
    {:countries countries
     :values location-values
     :heading (t :users/location)
     :privacy-notice (t :users/location-privacy)
     :map-id "profile-edit-map"
     :map-height-classes ["h-64"]
     :translator translator
     :locale locale})])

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
  [t {:keys [profile-url]}]
  [:div {:class ["flex" "flex-col-reverse" "sm:flex-row" "items-stretch" "sm:items-center"
                 "justify-between" "gap-3"]}
   [:a {:href profile-url
        :class (conj layout/secondary-button-classes "text-center")}
    (t :users/cancel)]
   [:button {:type "submit"
             :class (conj layout/primary-button-classes "cursor-pointer")}
    (layout/icon ["text-[18px]"] "save")
    [:span (t :users/save-profile)]]])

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
  [{:keys [action-url errors translator locale] :as model}]
  (let [t (translation/translator-fn translator locale)]
    [:div {:class page-classes}
     (page-head t model)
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
      (identity-fields t model)
      (description-field t (:description model))
      (location-section t model)
      (actions t model)]]))
