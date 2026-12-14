(ns galt.users.adapters.presentation.profile-completion
  "The lightweight first-login Profile Completion card: avatar, Display Name and Short Bio."
  (:require
   [galt.core.adapters.presentation-helpers :as presentation-helpers]
   [galt.core.views.datastar-helpers :refer [js-literal]]
   [galt.core.views.new-layout :as layout]
   [galt.shared.translation :as translation]))

(def ^:private page-classes
  ["flex" "min-h-[calc(100vh-12rem)]" "items-center" "justify-center" "py-10" "sm:py-16"])

(def ^:private card-classes
  ["w-full" "max-w-lg" "bg-surface-container-low" "border" "border-border-gold/30"
   "rounded-xl" "p-6" "sm:p-10" "shadow-xl" "flex" "flex-col" "gap-6"])

(def ^:private label-classes
  ["font-label" "text-label-sm" "uppercase" "text-on-surface-variant"])

(def ^:private input-classes
  ["w-full" "px-3.5" "py-2.5" "rounded" "bg-surface-container-lowest" "border"
   "border-border-subtle" "text-on-surface" "font-body" "text-body-md"
   "placeholder:text-text-muted" "focus:border-border-gold"
   "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])

(def ^:private hint-classes
  ["font-body" "text-body-sm" "text-text-muted"])

(defn- name-validation
  [t]
  (str "$displayNameError = $displayName.trim().length < 3"
       " ? " (js-literal (t :users/err-name-min))
       " : ($displayName.trim().length > 42"
       " ? " (js-literal (t :users/err-name-max)) " : '')"))

(defn- avatar-field
  [t {:keys [avatar avatar-value]}]
  [:div {:class ["flex" "items-center" "gap-4"]}
   [:div {:class ["w-16" "h-16" "shrink-0" "overflow-hidden" "rounded-full"
                  "flex" "items-center" "justify-center" "border"
                  "border-border-gold/50" "bg-surface-container" "text-primary-fixed"]}
    [:img {:id "avatar-preview"
           :class ["h-full" "w-full" "object-cover"]
           :src (or avatar presentation-helpers/default-user-avatar)
           :alt ""
           :data-attr:src (str "$avatarUrl || "
                               (js-literal presentation-helpers/default-user-avatar))}]]
   [:div {:class ["flex" "flex-col" "gap-1.5"]}
    [:label {:class ["inline-flex" "items-center" "gap-2" "px-3.5" "py-2"
                     "bg-surface-container-high" "hover:bg-surface-container-highest"
                     "border" "border-border-gold/30" "text-text-primary" "font-label"
                     "text-label-sm" "uppercase" "rounded-lg" "transition-colors"
                     "duration-150" "cursor-pointer" "self-start"]}
     (layout/icon ["text-base" "text-primary-fixed"] "upload")
     [:span (t :users/upload-avatar)]
     [:input {:type "file" :accept "image/jpeg,image/png" :name "uploaded-file"
              :class ["sr-only"] :data-bind "files"
              :data-on:change (str "$files && @post('/files?module=avatar&as=avatarUrl', "
                                   "{contentType: 'form'})")}]]
    [:span {:class hint-classes} (t :users/avatar-hint)]
    [:input {:type "hidden" :name "uploaded-url" :value (or avatar-value "")
             :data-bind "avatarUrl"}]]])

(defn- name-field
  [t name error]
  (let [classes (cond-> input-classes error (conj "border-status-error"))]
    [:div {:class ["flex" "flex-col" "gap-1.5"]}
     [:label {:class label-classes :for "display-name"} (t :users/display-name)]
     [:input (cond-> {:id "display-name" :type "text" :name "user-name"
                      :class classes :value name :required true
                      :data-bind "displayName"
                      :data-on:input (name-validation t)
                      :data-attr:aria-invalid "$displayNameError ? 'true' : 'false'"
                      :data-class:border-status-error "$displayNameError"}
               error (assoc :aria-invalid "true"))]
     [:p (cond-> {:role "alert"
                  :class (into ["items-center" "gap-1.5" "font-label" "text-label-xs"
                                "text-status-error"]
                               (if error ["flex"] ["hidden" "flex"]))
                  :data-class:hidden "!$displayNameError"})
      (layout/icon ["text-[15px]" "shrink-0"] "error")
      [:span {:data-text "$displayNameError"} (or error "")]]]))

(defn- bio-field
  [t description]
  [:div {:class ["flex" "flex-col" "gap-1.5"]}
   [:label {:class label-classes :for "short-bio"} (t :users/short-bio)]
   [:textarea {:id "short-bio" :name "user-description" :rows 3
               :class (conj input-classes "resize-none")
               :placeholder (t :users/short-bio-placeholder)}
    description]])

(defn present
  [{:keys [name avatar avatar-value description errors return-to skip-url action
           translator locale]}]
  (let [t (translation/translator-fn translator locale)
        name-error (some->> (first (:name errors))
                            (translation/translate-error translator locale))]
    [:div {:class page-classes}
     [:section {:class card-classes}
      [:div {:class ["flex" "flex-col" "gap-2"]}
       [:span {:class ["font-label" "text-label-sm" "uppercase" "text-primary-fixed"]}
        (t :users/optional-step)]
       [:h1 {:class ["font-headline" "text-headline-lg" "text-text-primary" "text-balance"]}
        (t :users/completion-heading)]
       [:p {:class ["font-body" "text-body-md" "text-on-surface-variant" "text-pretty"]}
        (t :users/completion-subtitle)]]
      [:form {:id "profile-completion-form"
              :class ["flex" "flex-col" "gap-5"]
              :enctype "multipart/form-data"
              :action action
              :method "POST"
              :data-signals (js-literal {:files []
                                         :displayName name
                                         :displayNameError (or name-error "")
                                         :avatarUrl (or avatar-value "")})
              :onkeydown (str "if (event.keyCode === 13 && event.target.type !== 'textarea') "
                              "{ event.preventDefault(); }")}
       [:input {:type "hidden" :name "_method" :value "PUT"}]
       (avatar-field t {:avatar avatar :avatar-value avatar-value})
       (name-field t name name-error)
       (bio-field t description)
       (when return-to
         [:input {:type "hidden" :name "return_to" :value return-to}])
       [:div {:class ["flex" "flex-col" "sm:flex-row-reverse" "gap-3" "pt-2"]}
        [:button {:type "submit"
                  :class (conj layout/primary-button-classes "flex-1" "cursor-pointer")}
         (t :users/save-continue)]
        [:a {:href (or skip-url "/")
             :class (conj layout/secondary-button-classes "flex-1")}
         (t :users/skip-for-now)]]]
      [:p {:class ["font-body" "text-body-sm" "text-text-muted" "text-center" "pt-2"
                   "border-t" "border-border-subtle"]}
       (t :users/change-later)]]]))
