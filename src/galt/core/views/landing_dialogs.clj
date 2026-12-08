(ns galt.core.views.landing-dialogs
  (:require
   [charred.api :as charred]))

(def join-dialog-id "join-dialog")
(def be-first-dialog-id "be-first-dialog")
(def start-group-dialog-id "start-group-dialog")
(def propose-dialog-id "propose-dialog")
(def suggestion-dialog-id "topic-suggestion-dialog")

(def ^:private modal-classes
  ["m-auto" "w-full" "max-w-md" "rounded-xl" "border" "border-border-gold/40"
   "bg-surface-container-low" "text-text-primary" "shadow-2xl"
   "backdrop:bg-canvas-base/80"])

(def ^:private primary-button-classes
  ["inline-flex" "items-center" "justify-center" "px-4" "py-2.5" "rounded-lg"
   "bg-primary" "hover:bg-primary-fixed" "text-on-primary" "font-label-md"
   "text-label-md" "uppercase" "transition-colors" "duration-150" "cursor-pointer"
   "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])

(def ^:private secondary-button-classes
  ["inline-flex" "items-center" "justify-center" "px-4" "py-2.5" "rounded-lg"
   "bg-surface-container-high" "hover:bg-surface-container-highest" "border"
   "border-border-gold/30" "text-text-primary" "font-label-md" "text-label-md"
   "uppercase" "transition-colors" "duration-150" "cursor-pointer"
   "focus-visible:outline-none" "focus-visible:ring-2" "focus-visible:ring-primary"])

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

(defn- sign-in-dialog
  [{:keys [id title copy login-href]}]
  [:dialog (dialog-attributes id)
   [:div {:class ["flex" "flex-col" "gap-4" "p-6"]}
    [:h2 {:id (str id "-title")
          :class ["font-headline-md" "text-headline-md" "text-text-primary"]}
     title]
    [:p {:class ["font-body-sm" "text-body-sm" "text-on-surface-variant" "text-pretty"]}
     copy]
    (button-row
     [[:button {:type "button"
                :data-on:click "$dialog = ''"
                :class secondary-button-classes}
       "Not now"]
      [:a {:href login-href :class primary-button-classes} "Log in"]])]])

(def ^:private field-label-classes
  ["font-label-sm" "text-label-sm" "uppercase" "tracking-wider" "text-on-surface-variant"])

(def ^:private input-classes
  ["w-full" "bg-surface-container-lowest" "border" "border-border-subtle"
   "focus:border-border-gold" "text-on-surface" "rounded" "px-3" "py-2"
   "font-body-sm" "text-body-sm" "focus:outline-none"])

(def ^:private field-error-classes
  ["font-body-sm" "text-body-sm" "text-status-error"])

(defn- suggestion-form
  []
  [:form {:id "topic-suggestion-form"
          :class ["flex" "flex-col" "gap-4"]
          :data-show "!$suggestionSent"
          :data-on:submit__prevent "@post('/learn/topic-suggestions')"}
   [:div {:class ["flex" "flex-col" "gap-1.5"]}
    [:label {:for "topic-suggestion-title" :class field-label-classes} "Topic title"]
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
     "What should it be about?"]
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
               :class secondary-button-classes}
      "Cancel"]
     [:button {:type "submit" :class primary-button-classes}
      "Submit suggestion"]])])

(defn- suggestion-thanks
  []
  [:div {:class ["flex" "flex-col" "gap-4"]
         :style "display: none"
         :data-show "$suggestionSent"}
   [:p {:class ["font-body-md" "text-body-md" "text-on-surface-variant" "text-pretty"]}
    "Thank you for your suggestion."]
   (button-row
    [[:button {:type "button"
               :data-on:click "$dialog = ''"
               :class primary-button-classes}
      "Close"]])])

(defn- suggestion-dialog
  []
  [:dialog (assoc (dialog-attributes suggestion-dialog-id)
                  :data-signals (charred/write-json-str {:title "" :description ""
                                                         :titleError "" :descriptionError ""
                                                         :suggestionSent false})
                  :data-on:close "$dialog = ''; $suggestionSent = false"
                  :data-on:click "evt.target === el && ($dialog = '', $suggestionSent = false)")
   [:div {:class ["flex" "flex-col" "gap-4" "p-6"]}
    [:h2 {:id (str suggestion-dialog-id "-title")
          :class ["font-headline-md" "text-headline-md" "text-text-primary"]}
     "Propose a Lesson Topic"]
    [:div {:id "topic-suggestion-form-slot"}
     (suggestion-form)
     (suggestion-thanks)]]])

(def ^:private anonymous-dialog-specs
  [{:id join-dialog-id
    :title "Join the founding phase"
    :copy "By logging in you can join the founding phase: add your city to the map, find allies near you and shape the curriculum. No email, no KYC: log in with Nostr or Lightning."
    :login-href "/login"}
   {:id be-first-dialog-id
    :title "Be the first in your area"
    :copy "By logging in you can set your city on the map and seed the first circle in your area."
    :login-href "/login"}
   {:id start-group-dialog-id
    :title "Start a Group"
    :copy "By logging in you can start a group and set its rules."
    :login-href "/login?return_to=/groups/new"}
   {:id propose-dialog-id
    :title "Propose a Lesson Topic"
    :copy "To suggest a topic, please log in first. No personal information needed."
    :login-href "/login"}])

(defn dialogs
  [signed-in?]
  (if signed-in?
    (list (suggestion-dialog))
    (map sign-in-dialog anonymous-dialog-specs)))
