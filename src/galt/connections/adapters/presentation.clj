(ns galt.connections.adapters.presentation
  (:require
   [clojure.string :as str]
   [galt.connections.domain.entities.connection :as connection]
   [galt.core.views.datastar-helpers :refer [js-literal]]
   [galt.core.views.new-layout :as layout]
   [galt.shared.translation :as translation]))

(def ^:private action-classes
  ["inline-flex" "items-center" "justify-center" "gap-2" "px-4" "py-2.5"
   "min-h-[44px]" "rounded-lg" "font-label" "text-label-sm" "uppercase"
   "tracking-wider" "transition-colors" "shrink-0" "w-full" "sm:w-auto"])

(def ^:private primary-action-classes
  (into action-classes
        ["bg-primary" "hover:bg-primary-fixed" "text-on-primary"]))

(def ^:private quiet-action-classes
  (into action-classes
        ["bg-surface-container" "border" "border-border-subtle"
         "text-on-surface-variant"]))

(def ^:private connected-action-classes
  (into action-classes
        ["bg-primary-container" "border" "border-border-gold"
         "text-on-primary-container"]))

(def ^:private card-classes
  ["flex" "items-center" "justify-between" "gap-2.5" "p-3" "rounded-lg"
   "bg-surface-container" "border" "border-border-subtle"
   "hover:border-primary/50" "transition-colors" "group" "min-w-0"])

(def ^:private person-avatar-classes
  ["w-10" "h-10" "rounded-full" "object-cover" "border" "border-border-gold"
   "shrink-0"])

(def ^:private grid-classes
  ["grid" "grid-cols-1" "sm:grid-cols-2" "lg:grid-cols-3" "gap-3"])

(defn person-card
  "One accepted Connection. `:name`, `:handle-label`, `:href`, `:avatar-url`
  and `:mutual?` come from people-view-model."
  [{:keys [name handle-label href avatar-url mutual? translator locale]}]
  (let [t (translation/translator-fn translator locale)]
    [:a {:href href :class card-classes}
     [:div {:class ["flex" "items-center" "gap-3" "min-w-0"]}
      [:img {:src avatar-url :alt "" :class person-avatar-classes}]
      [:div {:class ["min-w-0"]}
       [:span {:class ["font-body" "text-body-sm" "font-semibold" "text-text-primary"
                       "group-hover:text-primary-fixed" "transition-colors"
                       "block" "truncate"]}
        name]
       (when handle-label
         [:span {:class ["font-label" "text-label-xs" "text-secondary"
                         "block" "truncate"]}
          handle-label])]]
     (when mutual?
       [:span {:class ["material-symbols-outlined" "text-[16px]" "text-primary-fixed"
                       "shrink-0"]
               :title (t :connections/common-connection)
               :aria-label (t :connections/common-connection)}
        "handshake"])]))

(def ^:private modal-dialog-classes
  ["overflow-hidden" "w-[calc(100%-2rem)]" "max-w-lg" "m-auto" "p-0"
   "bg-surface-container-low" "text-text-primary" "border" "border-border-gold"
   "rounded-xl" "shadow-[0_4px_24px_rgba(0,0,0,0.6)]"
   "backdrop:bg-canvas-base/75" "backdrop:backdrop-blur-md"])

(def ^:private modal-close-classes
  ["flex" "items-center" "justify-center" "shrink-0" "w-8" "h-8" "rounded-lg"
   "bg-surface-container" "border" "border-border-subtle" "text-text-muted"
   "transition-colors" "hover:bg-surface-container-high"
   "hover:text-text-primary" "cursor-pointer"])

(def ^:private modal-textarea-classes
  ["w-full" "px-3.5" "py-2.5" "font-body" "text-body-sm" "leading-relaxed"
   "bg-surface-container-lowest" "text-on-surface"
   "placeholder:text-text-muted" "border" "border-border-subtle" "rounded-lg"
   "focus:border-primary" "focus:outline-none" "focus-visible:ring-2"
   "focus-visible:ring-primary"])

(def ^:private modal-cancel-classes
  ["px-4" "py-2.5" "min-h-10" "font-label" "text-label-xs" "uppercase"
   "tracking-wider" "bg-surface-container" "text-text-primary" "border"
   "border-border-subtle" "rounded-lg" "transition-colors"
   "hover:bg-surface-container-high" "cursor-pointer"])

(def ^:private modal-submit-classes
  ["inline-flex" "items-center" "justify-center" "gap-2" "px-5" "py-2.5"
   "min-h-10" "font-label" "text-label-xs" "uppercase" "tracking-wider"
   "bg-primary" "text-on-primary" "rounded-lg" "transition-colors"
   "hover:bg-primary-fixed" "cursor-pointer" "disabled:opacity-40"
   "disabled:cursor-not-allowed" "disabled:hover:bg-primary"])

(def ^:private modal-error-classes
  ["hidden" "flex" "items-center" "gap-1.5" "font-label" "text-label-xs"
   "text-status-error"])

(defn- recipient-meta
  [handle-label location-label]
  (let [parts (remove str/blank? [handle-label location-label])]
    (when (seq parts)
      (str/join " • " parts))))

(defn connection-action
  "The banner control for another User's Profile. Returns nil for :self and
  :anonymous so the caller can render Edit Profile or nothing."
  [{:keys [state accept-url translator locale]}]
  (let [t (translation/translator-fn translator locale)]
    (case state
      :none
      [:div {:id "profile-connection-action" :class ["shrink-0"]}
       [:button {:type "button"
                 :class (conj primary-action-classes "cursor-pointer")
                 :data-on:click (str "$connectNote = "
                                     (js-literal (t :connections/default-note))
                                     "; $connectNoteError = ''; $connectModalOpen = true")}
        (layout/icon ["text-[16px]"] "person_add")
        [:span (t :connections/connect)]]]

      :pending-outgoing
      [:div {:id "profile-connection-action" :class ["shrink-0"]}
       [:button {:type "button" :disabled true :aria-disabled "true"
                 :class quiet-action-classes}
        (layout/icon ["text-[16px]"] "schedule")
        [:span (t :connections/pending)]]]

      :pending-incoming
      [:div {:id "profile-connection-action" :class ["shrink-0"]}
       [:button {:type "button"
                 :class (conj primary-action-classes "cursor-pointer")
                 :data-on:click (str "@post('" accept-url "')")}
        (layout/icon ["text-[16px]"] "handshake")
        [:span (t :connections/accept-connection)]]]

      :connected
      [:div {:id "profile-connection-action" :class ["shrink-0"]}
       [:span {:class connected-action-classes :aria-disabled "true"}
        (layout/icon ["text-[16px]"] "check_circle")
        [:span (t :connections/connected)]]]

      nil)))

(defn connect-modal
  "Native dialog for composing the personal note on a Connection request.
  Rendered only when the viewer can send a new request (:state :none)."
  [{:keys [banner user location-label translator locale]}]
  (when (= :none (:state banner))
    (let [t (translation/translator-fn translator locale)
          {:keys [name handle-label avatar-url]} user
          connect-url (:connect-url banner)
          min-len connection/min-note-length
          max-len connection/max-note-length
          default-note (t :connections/default-note)]
      [:dialog {:id "connect-modal"
                :aria-labelledby "connect-modal-title"
                :class modal-dialog-classes
                :data-signals (js-literal {:connect-modal-open false
                                           :connect-note default-note
                                           :connect-note-error ""})
                :data-effect "$connectModalOpen ? (el.open || el.showModal()) : (el.open && el.close())"
                :data-on:close "$connectModalOpen = false; $connectNoteError = ''"
                :data-on:click "evt.target === el && ($connectModalOpen = false)"}
       [:div {:class ["flex" "items-center" "justify-between" "gap-3"
                      "px-5" "py-4" "border-b" "border-border-subtle" "sm:px-6"]}
        [:div {:class ["flex" "items-center" "gap-2.5" "min-w-0"]}
         (layout/icon ["shrink-0" "text-[20px]" "text-primary-fixed"] "person_add")
         [:h2 {:id "connect-modal-title"
               :class ["truncate" "font-headline" "text-headline-sm"
                       "text-text-primary"]}
          (t :connections/connect-with name)]]
        [:button {:type "button"
                  :aria-label (t :connections/close-dialog)
                  :class modal-close-classes
                  :data-on:click "$connectModalOpen = false"}
         (layout/icon ["text-[18px]"] "close")]]
       [:form {:method "POST"
               :action connect-url
               :class ["p-5" "space-y-4" "sm:p-6"]
               :data-on:submit__prevent
               (str "$connectNoteError = ''; "
                    "$connectNote.trim().length >= " min-len " && "
                    "$connectNote.trim().length <= " max-len " && "
                    "@post('" connect-url "')")}
        [:div {:class ["flex" "items-center" "gap-3" "p-3"
                       "bg-surface-container" "border" "border-border-subtle"
                       "rounded-lg"]}
         [:img {:src avatar-url
                :alt name
                :class ["shrink-0" "w-11" "h-11" "object-cover" "rounded-full"
                        "border" "border-border-gold"]}]
         [:div {:class ["min-w-0"]}
          [:span {:class ["block" "truncate" "font-body" "text-body-sm"
                          "font-semibold" "text-text-primary"]}
           name]
          (when-let [meta-line (recipient-meta handle-label location-label)]
            [:span {:class ["block" "truncate" "font-label" "text-label-xs"
                            "text-secondary"]}
             meta-line])]]
        [:p {:class ["font-body" "text-body-sm" "text-pretty"
                     "text-on-surface-variant"]}
         (t :connections/modal-intro-before)
         [:strong {:class ["text-text-primary"]} name]
         (t :connections/modal-intro-after)]
        [:div {:class ["space-y-2"]}
         [:div {:class ["flex" "items-center" "justify-between" "gap-2"]}
          [:label {:for "connect-message-input"
                   :class ["font-label" "text-label-xs" "uppercase"
                           "tracking-wider" "text-on-surface-variant"]}
           (t :connections/personal-note)]
          [:span {:id "connect-message-count"
                  :class ["font-label" "text-label-xs" "tabular-nums"
                          "text-text-muted"]
                  :data-text (str "`${$connectNote.trim().length} / " max-len "`")}
           (str (count default-note) " / " max-len)]]
         [:textarea {:id "connect-message-input"
                     :name "note"
                     :rows 4
                     :minlength min-len
                     :maxlength max-len
                     :required true
                     :data-bind "connectNote"
                     :data-on:input "$connectNoteError = ''"
                     :class modal-textarea-classes}
          default-note]
         [:p {:id "connect-note-hint"
              :class ["hidden" "font-label" "text-label-xs" "text-text-muted"]
              :data-class:hidden (str "$connectNote.trim().length >= " min-len)}
          (t :connections/minimum-chars min-len)]
         [:p {:id "connect-note-error"
              :role "alert"
              :class modal-error-classes
              :data-class:hidden "!$connectNoteError"}
          (layout/icon ["shrink-0" "text-[15px]"] "error")
          [:span {:data-text "$connectNoteError"}]]]
        [:div {:class ["flex" "flex-col-reverse" "items-stretch" "justify-end"
                       "gap-2.5" "pt-2" "sm:flex-row" "sm:items-center"]}
         [:button {:type "button"
                   :class modal-cancel-classes
                   :data-on:click "$connectModalOpen = false"}
          (t :connections/cancel)]
         [:button {:type "submit"
                   :class modal-submit-classes
                   :data-attr:disabled (str "$connectNote.trim().length < " min-len
                                            " || $connectNote.trim().length > " max-len)}
          (layout/icon ["text-[16px]"] "send")
          [:span (t :connections/send-request)]]]]])))

(defn people-tab
  "The reusable People tab button. Place it in the Connections tablist next to
  the Groups tab, or use people-section for the whole People panel."
  [{:keys [total active? on-click translator locale]}]
  (let [t (translation/translator-fn translator locale)
        active? (if (some? active?) active? true)]
    [:button (cond-> {:type "button"
                      :role "tab"
                      :id "connections-people-tab"
                      :aria-selected (if active? "true" "false")
                      :class (if active?
                               ["px-4" "py-1.5" "rounded-md" "font-label" "text-label-xs"
                                "uppercase" "tracking-wider" "transition-colors"
                                "whitespace-nowrap" "bg-primary" "text-on-primary"]
                               ["px-4" "py-1.5" "rounded-md" "font-label" "text-label-xs"
                                "uppercase" "tracking-wider" "transition-colors"
                                "whitespace-nowrap" "text-text-muted" "hover:text-text-primary"])}
               on-click (assoc :data-on:click on-click))
     (t :connections/people-tab)
     " ("
     [:span {:id "connections-people-count" :class ["tabular-nums"]}
      (str (or total 0))]
     ")"]))

(defn people-search
  "The debounced People filter. Sends `connectionsQuery` and resets paging."
  [{:keys [query people-url translator locale]}]
  (let [t (translation/translator-fn translator locale)]
    [:div {:class ["flex" "items-center" "gap-2" "px-3.5" "py-2" "rounded-lg"
                   "bg-surface-container-lowest" "border" "border-border-subtle"
                   "focus-within:border-primary" "w-full" "sm:w-64"]}
     (layout/icon ["text-[16px]" "text-outline" "shrink-0"] "search")
     [:input {:id "connections-people-search"
              :type "text"
              :name "connections-query"
              :autocomplete "off"
              :value (or query "")
              :placeholder (t :connections/filter-placeholder)
              :class ["w-full" "bg-transparent" "border-0" "p-0" "font-body"
                      "text-body-sm" "text-on-surface" "placeholder:text-text-muted"
                      "focus:outline-none" "focus-visible:ring-2"
                      "focus-visible:ring-primary"]
              :data-bind "connectionsQuery"
              :data-on:input__debounce.300ms
              (str "$connectionsOffset = 0; @get('" people-url "?patch-mode=inner')")}]]))

(defn common-connections-switch
  "The mutual-only filter switch. Rendered only when a signed-in User views
  another User's Profile (`:show-common?`)."
  [{:keys [show-common? common-only? people-url translator locale]}]
  (when show-common?
    (let [t (translation/translator-fn translator locale)]
      [:button {:type "button"
                :id "common-connections-switch"
                :role "switch"
                :aria-checked (if common-only? "true" "false")
                :class ["inline-flex" "items-center" "gap-2.5" "px-3" "py-1.5"
                        "rounded-full" "bg-surface-container" "border"
                        "border-border-subtle" "hover:border-primary/50"
                        "transition-colors" "cursor-pointer" "select-none"]
                :data-on:click
                (str "$connectionsCommonOnly = !$connectionsCommonOnly; "
                     "$connectionsOffset = 0; "
                     "@get('" people-url "?patch-mode=inner')")}
       [:span {:class ["font-label" "text-label-xs" "uppercase" "tracking-wider"
                       "text-on-surface-variant"]}
        (t :connections/common-connections)]
       [:span {:class ["relative" "inline-flex" "items-center" "w-9" "h-5"
                       "rounded-full" "border" "transition-colors" "shrink-0"
                       (if common-only?
                         "bg-primary border-primary"
                         "bg-surface-container-highest border-border")]}
        [:span {:class ["inline-block" "w-3.5" "h-3.5" "rounded-full"
                        "transition-transform" "duration-200"
                        (if common-only?
                          "translate-x-4 bg-on-primary"
                          "translate-x-0.5 bg-text-muted")]}]]])))

(defn people-results
  "The People grid, empty state and infinite-scroll sentinel. The root carries
  the paging signals and is the outer-patch target for search and filtering."
  [{:keys [people empty? exhausted? next-offset common-only? summary people-url translator locale]}]
  (let [t (translation/translator-fn translator locale)]
    [:div {:id "connections-people-results"
           :data-signals (js-literal {:connections-offset (or next-offset 0)
                                      :connections-exhausted (boolean exhausted?)
                                      :connections-common-only (boolean common-only?)})}
     [:div {:id "connections-people-grid"
            :class grid-classes
            :style "overflow-anchor: none;"}
      (map person-card people)]
     [:div {:id "connections-people-empty"
            :class (if empty?
                     ["py-8" "text-center" "font-body" "text-body-sm" "text-text-muted"]
                     ["hidden" "py-8" "text-center" "font-body" "text-body-sm"
                      "text-text-muted"])}
      (t :connections/no-matching)]
     [:div {:id "connections-people-sentinel"
            :class ["pt-2" "flex" "flex-col" "items-center" "justify-center" "gap-2"]
            :data-on-intersect
            (str "$connectionsOffset > 0 && !$connectionsExhausted && "
                 "@get('" people-url "?patch-mode=append')")}
      [:span {:id "connections-people-summary"
              :class ["font-label" "text-label-xs" "text-text-muted"]}
       summary]]]))

(defn people-section
  "Search, Common connections switch and People results in one panel. Compose
  the tablist yourself if the Groups tab shares the row."
  [model]
  [:div {:class ["space-y-4"]}
   (common-connections-switch model)
   (people-search model)
   (people-results model)])

(defn people-fragment
  "A standalone People tab plus panel, used as the non-Datastar response of the
  People endpoint and as an easy mount point for Profile View."
  [model]
  [:div {:id "connections-people-component" :class ["space-y-4"]}
   (people-tab model)
   (people-section model)])
