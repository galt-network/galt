(ns galt.core.views.landing-dialogs
  (:require
   [charred.api :as charred]
   [galt.core.views.landing-buttons :as buttons]
   [galt.shared.translation :as translation]))

(def join-dialog-id "join-dialog")
(def be-first-dialog-id "be-first-dialog")
(def start-group-dialog-id "start-group-dialog")
(def propose-dialog-id "propose-dialog")
(def suggestion-dialog-id "topic-suggestion-dialog")

(def ^:private modal-classes
  ["m-auto" "w-full" "max-w-md" "rounded-xl" "border" "border-border-gold/40"
   "bg-surface-container-low" "text-text-primary" "shadow-2xl"
   "backdrop:bg-canvas-base/80"])

(defn open-dialog
  [dialog-id]
  (str "$dialog = '" dialog-id "'"))

(defn- dialog-attributes
  [dialog-id]
  {:id dialog-id
   :aria-labelledby (str dialog-id "-title")
   :class modal-classes
   :data-effect (str "$dialog === '" dialog-id "'"
                     " ? (el.open || el.showModal())"
                     " : (el.open && el.close())")
   :data-on:close "$dialog = ''"
   :data-on:click "evt.target === el && ($dialog = '')"})

(defn- button-row
  [buttons]
  (into [:div {:class ["flex" "flex-col-reverse" "sm:flex-row" "justify-end"
                        "gap-3" "pt-2"]}]
        buttons))

(defn- anonymous-login-dialog
  [t {:keys [id title-key copy-key login-href]}]
  [:dialog (dialog-attributes id)
   [:div {:class ["flex" "flex-col" "gap-4" "p-6"]}
    [:h2 {:id (str id "-title")
          :class ["font-headline" "text-headline-md" "text-text-primary"]}
     (t title-key)]
    [:p {:class ["font-body" "text-body-sm" "text-on-surface-variant" "text-pretty"]}
     (t copy-key)]
    (button-row
     [[:button {:type "button"
                :data-on:click "$dialog = ''"
                :class buttons/secondary-dialog-classes}
       (t :landing/not-now)]
      [:a {:href login-href :class buttons/primary-dialog-classes} (t :nav/login)]])]])

(def ^:private field-label-classes
  ["font-label" "text-label-sm" "uppercase" "tracking-wider" "text-on-surface-variant"])

(def ^:private input-classes
  ["w-full" "bg-surface-container-lowest" "border" "border-border-subtle"
   "focus:border-border-gold" "text-on-surface" "rounded" "px-3" "py-2"
   "font-body" "text-body-sm" "focus:outline-none"])

(def ^:private field-error-classes
  ["font-body" "text-body-sm" "text-status-error"])

(defn- suggestion-form
  [t]
  [:form {:id "topic-suggestion-form"
          :class ["flex" "flex-col" "gap-4"]
          :data-show "!$suggestionSent"
          :data-on:submit__prevent "@post('/learn/topic-suggestions')"}
   [:div {:class ["flex" "flex-col" "gap-1.5"]}
    [:label {:for "topic-suggestion-title" :class field-label-classes} (t :landing/topic-title-label)]
    [:input {:id "topic-suggestion-title"
             :name "title"
             :type "text"
             :maxlength "120"
             :data-bind "title"
             :class input-classes}]
    [:p {:id "topic-title-error"
         :class field-error-classes
         :data-show "$titleError !== ''"
         :data-text "$titleError"}]]
   [:div {:class ["flex" "flex-col" "gap-1.5"]}
    [:label {:for "topic-suggestion-description" :class field-label-classes}
     (t :landing/topic-desc-label)]
    [:textarea {:id "topic-suggestion-description"
                :name "description"
                :rows "5"
                :maxlength "2000"
                :data-bind "description"
                :class input-classes}]
    [:p {:id "topic-description-error"
         :class field-error-classes
         :data-show "$descriptionError !== ''"
         :data-text "$descriptionError"}]]
   (button-row
    [[:button {:type "button"
               :data-on:click "$dialog = ''"
               :class buttons/secondary-dialog-classes}
      (t :common/cancel)]
     [:button {:type "submit" :class buttons/primary-dialog-classes}
      (t :landing/submit-suggestion)]])])

(defn- suggestion-thanks
  [t]
  [:div {:class ["flex" "flex-col" "gap-4"]
         :style "display: none"
         :data-show "$suggestionSent"}
   [:p {:class ["font-body" "text-body-md" "text-on-surface-variant" "text-pretty"]}
    (t :landing/suggestion-thanks)]
   (button-row
    [[:button {:type "button"
               :data-on:click "$dialog = ''"
               :class buttons/primary-dialog-classes}
      (t :common/close)]])])

(defn- suggestion-dialog
  [t]
  [:dialog (assoc (dialog-attributes suggestion-dialog-id)
                  :data-signals (charred/write-json-str {:title "" :description ""
                                                         :titleError "" :descriptionError ""
                                                         :suggestionSent false})
                  :data-on:close "$dialog = ''; $suggestionSent = false"
                  :data-on:click "evt.target === el && ($dialog = '', $suggestionSent = false)")
   [:div {:class ["flex" "flex-col" "gap-4" "p-6"]}
    [:h2 {:id (str suggestion-dialog-id "-title")
          :class ["font-headline" "text-headline-md" "text-text-primary"]}
     (t :landing/propose-topic-cta)]
    [:div {:id "topic-suggestion-form-slot"}
     (suggestion-form t)
     (suggestion-thanks t)]]])

(def ^:private anonymous-dialog-specs
  [{:id join-dialog-id
    :title-key :landing/dialog-join-title
    :copy-key :landing/dialog-join-copy
    :login-href "/login"}
   {:id be-first-dialog-id
    :title-key :landing/dialog-be-first-title
    :copy-key :landing/dialog-be-first-copy
    :login-href "/login"}
   {:id start-group-dialog-id
    :title-key :landing/dialog-start-group-title
    :copy-key :landing/dialog-start-group-copy
    :login-href "/login?return_to=/groups/new"}
   {:id propose-dialog-id
    :title-key :landing/dialog-propose-title
    :copy-key :landing/dialog-propose-copy
    :login-href "/login"}])

(defn dialogs
  ([signed-in?] (dialogs signed-in? {}))
  ([signed-in? opts]
   (let [t (translation/translator-fn opts)]
     (if signed-in?
       (list (suggestion-dialog t))
       (map (partial anonymous-login-dialog t) anonymous-dialog-specs)))))
