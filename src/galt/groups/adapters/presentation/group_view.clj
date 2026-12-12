(ns galt.groups.adapters.presentation.group-view
  "The public Group View page in the Sovereign Unified Tailwind layout."
  (:require
    [cheshire.core :as json]
    [clojure.string :as str]
    [galt.core.adapters.presentation-helpers :refer [render-safe-markdown]]
    [galt.core.views.new-layout :as layout]
    [java-time.api :as jt])
  (:import
    [java.time.format DateTimeFormatter]
    [java.util Locale]))

(def ^:private page-classes
  ["max-w-4xl" "mx-auto" "pt-4" "pb-6" "space-y-6" "sm:px-6" "md:py-6"
   "lg:px-8"])

(def ^:private back-link-classes
  ["inline-flex" "items-center" "gap-1.5" "font-label" "text-label-sm"
   "uppercase" "tracking-wider" "text-text-muted" "transition-colors"
   "hover:text-primary-fixed"])

(def ^:private banner-classes
  ["p-5" "bg-surface-container-low" "border-border" "rounded-xl" "border"
   "sm:p-8"])

(def ^:private group-avatar-classes
  ["w-32" "h-32" "mx-auto" "shrink-0" "object-cover" "border-border-gold"
   "rounded-2xl" "border-2" "sm:w-36" "sm:h-36" "sm:mx-0"])

(def ^:private role-badge-classes
  ["inline-flex" "items-center" "gap-1" "px-2.5" "py-0.5" "font-label"
   "text-label-xs" "uppercase" "tracking-wider" "bg-primary-container"
   "border-border-gold" "text-on-primary-container" "rounded-full" "border"])

(def ^:private deleted-badge-classes
  ["inline-flex" "items-center" "gap-1" "px-2.5" "py-0.5" "font-label"
   "text-label-xs" "uppercase" "tracking-wider" "bg-surface-container"
   "border-status-error/40" "text-status-error" "rounded-full" "border"])

(def ^:private edit-action-classes
  ["inline-flex" "items-center" "justify-center" "min-h-11" "gap-2"
   "px-4" "py-2.5" "font-label" "text-label-sm" "uppercase" "tracking-wider"
   "whitespace-nowrap" "bg-primary" "text-on-primary" "rounded-lg"
   "transition-colors" "hover:bg-primary-fixed"])

(def ^:private secondary-action-classes
  ["inline-flex" "items-center" "justify-center" "min-h-11" "gap-2"
   "px-4" "py-2.5" "font-label" "text-label-sm" "uppercase" "tracking-wider"
   "whitespace-nowrap" "bg-surface-container" "border-border-subtle"
   "text-text-primary" "rounded-lg" "border" "transition-colors"
   "hover:bg-surface-container-high" "cursor-pointer"])

(def ^:private leave-action-classes
  ["inline-flex" "items-center" "justify-center" "min-h-11" "gap-2"
   "px-4" "py-2.5" "font-label" "text-label-sm" "uppercase" "tracking-wider"
   "whitespace-nowrap" "bg-surface-container" "border-border-subtle"
   "text-status-error" "rounded-lg" "border" "transition-colors"
   "hover:bg-surface-container-high" "cursor-pointer"])

(def ^:private pending-action-classes
  ["inline-flex" "items-center" "justify-center" "min-h-11" "gap-2"
   "px-4" "py-2.5" "font-label" "text-label-sm" "uppercase" "tracking-wider"
   "whitespace-nowrap" "bg-surface-container-lowest" "border-border-gold"
   "text-primary-fixed" "rounded-lg" "border" "cursor-default"])

(def ^:private full-width-edit-action-classes
  (into (into ["w-full"] edit-action-classes) ["sm:w-auto"]))

(def ^:private full-width-pending-action-classes
  (into (into ["w-full"] pending-action-classes) ["sm:w-auto"]))

(def ^:private approve-action-classes
  ["inline-flex" "items-center" "justify-center" "min-h-[34px]"
   "whitespace-nowrap" "px-3" "py-1.5" "font-label" "text-label-xs"
   "uppercase" "tracking-wider" "bg-primary" "text-on-primary" "rounded-lg"
   "transition-colors" "hover:bg-primary-fixed" "cursor-pointer"])

(def ^:private decline-action-classes
  ["inline-flex" "items-center" "justify-center" "min-h-[34px]"
   "whitespace-nowrap" "px-3" "py-1.5" "font-label" "text-label-xs"
   "uppercase" "tracking-wider" "bg-surface-container-lowest"
   "border-border-subtle" "text-text-primary" "rounded-lg" "border"
   "transition-colors" "hover:bg-surface-container-high" "cursor-pointer"])

(def ^:private invite-action-classes
  ["inline-flex" "items-center" "justify-center" "min-h-[34px]"
   "whitespace-nowrap" "px-3" "py-1.5" "font-label" "text-label-xs"
   "uppercase" "tracking-wider" "bg-primary" "text-on-primary" "rounded-lg"
   "transition-colors" "hover:bg-primary-fixed" "cursor-pointer"])

(def ^:private remove-action-classes
  ["inline-flex" "items-center" "justify-center" "whitespace-nowrap"
   "px-2.5" "py-1" "font-label" "text-label-xs" "uppercase" "tracking-wider"
   "bg-surface-container-lowest" "border-border-subtle" "text-status-error"
   "rounded-md" "border" "transition-colors"
   "hover:bg-surface-container-high" "cursor-pointer"])

(def ^:private about-with-map-classes
  ["min-w-0" "p-5" "space-y-4" "bg-surface-container-low" "border-border"
   "rounded-xl" "border" "sm:p-7" "lg:col-span-7"])

(def ^:private about-full-width-classes
  ["min-w-0" "p-5" "space-y-4" "bg-surface-container-low" "border-border"
   "rounded-xl" "border" "sm:p-7" "lg:col-span-12"])

(def ^:private map-section-classes
  ["relative" "flex" "flex-col" "min-w-0" "min-h-[260px]" "overflow-hidden"
   "bg-surface-container-low" "border-border" "rounded-xl" "border"
   "lg:col-span-5"])

(def ^:private map-classes
  ["w-full" "flex-1" "min-h-[260px]"])

(def ^:private coordinates-badge-classes
  ["absolute" "top-3" "right-3" "z-20" "inline-flex" "items-center"
   "pointer-events-none" "gap-1.5" "px-2.5" "py-1"
   "bg-surface-container-lowest/90" "border-border-subtle" "rounded-md"
   "border" "shadow-sm" "backdrop-blur-md"])

(def ^:private section-classes
  ["min-w-0" "p-5" "space-y-5" "bg-surface-container-low" "border-border"
   "rounded-xl" "border" "sm:p-8"])

(def ^:private tab-track-classes
  ["inline-flex" "p-1" "bg-surface-container-lowest" "border-border-subtle"
   "rounded-lg" "border"])

(def ^:private tab-active-classes
  ["px-3.5" "py-1.5" "font-label" "text-label-xs" "uppercase"
   "tracking-wider" "bg-primary" "text-on-primary" "rounded-md"
   "transition-colors" "cursor-pointer"])

(def ^:private tab-inactive-classes
  ["px-3.5" "py-1.5" "font-label" "text-label-xs" "uppercase"
   "tracking-wider" "text-text-muted" "rounded-md" "transition-colors"
   "hover:text-text-primary" "cursor-pointer"])

(def ^:private events-grid-classes
  ["grid" "grid-cols-1" "gap-3.5" "md:grid-cols-2"])

(def ^:private event-card-classes
  ["flex" "items-start" "min-w-0" "gap-3.5" "p-3.5" "bg-surface-container"
   "border-border-subtle" "rounded-lg" "border" "transition-colors"
   "hover:border-primary/50" "group"])

(def ^:private event-image-classes
  ["w-16" "h-16" "shrink-0" "object-cover" "border-border-gold" "rounded-lg"
   "border"])

(def ^:private upcoming-pill-classes
  ["shrink-0" "px-2" "py-0.5" "font-label" "text-label-xs" "uppercase"
   "bg-primary-container" "border-border-gold" "text-on-primary-container"
   "rounded-full" "border"])

(def ^:private past-pill-classes
  ["shrink-0" "px-2" "py-0.5" "font-label" "text-label-xs" "uppercase"
   "bg-surface-container-lowest" "border-border-subtle" "text-text-muted"
   "rounded-full" "border"])

(def ^:private member-count-badge-classes
  ["inline-flex" "items-center" "justify-center" "px-2.5" "py-0.5"
   "font-label" "text-label-xs" "tabular-nums" "bg-surface-container"
   "border-border-subtle" "text-secondary" "rounded-full" "border"])

(def ^:private search-box-classes
  ["flex" "items-center" "w-full" "gap-2" "px-3.5" "py-2"
   "bg-surface-container-lowest" "border-border-subtle" "rounded-lg" "border"
   "focus-within:border-primary" "sm:w-64"])

(def ^:private search-input-classes
  ["w-full" "p-0" "font-body" "text-body-sm" "bg-transparent" "border-0"
   "text-on-surface" "placeholder:text-text-muted" "focus:outline-none"])

(def ^:private members-grid-classes
  ["grid" "grid-cols-1" "gap-3" "sm:grid-cols-2"])

(def ^:private member-card-classes
  ["flex" "items-center" "justify-between" "min-w-0" "gap-2.5" "p-3"
   "bg-surface-container" "border-border-subtle" "rounded-lg" "border"])

(def ^:private member-avatar-classes
  ["w-10" "h-10" "shrink-0" "object-cover" "border-border-gold"
   "rounded-full" "border"])

(def ^:private founder-pill-classes
  ["px-2" "py-0.5" "font-label" "text-label-xs" "uppercase"
   "bg-primary-container" "border-border-gold" "text-on-primary-container"
   "rounded-full" "border"])

(def ^:private admin-pill-classes
  ["px-2" "py-0.5" "font-label" "text-label-xs" "uppercase"
   "bg-surface-container-high" "border-border" "text-secondary" "rounded-full"
   "border"])

(def ^:private member-pill-classes
  ["px-2" "py-0.5" "font-label" "text-label-xs" "uppercase"
   "bg-surface-container-lowest" "border-border-subtle"
   "text-on-surface-variant" "rounded-full" "border"])

(def ^:private event-date-format
  (DateTimeFormatter/ofPattern "MMM d, uuuu • HH:mm" Locale/US))

(defn- event-date
  [start-time]
  (when start-time
    (jt/format event-date-format start-time)))

(defn- member-label
  [count]
  (str count " " (if (= 1 count) "member" "members")))

(defn location-label
  "The Group Location as a single line: name and country when both are known."
  [location country-name]
  (let [parts (remove str/blank? [(:name location) country-name])]
    (when (seq parts)
      (str/join " • " parts))))

(defn- coordinates-label
  [{:keys [latitude longitude]}]
  (when (and (number? latitude) (number? longitude))
    (format "%.4f, %.4f" (double latitude) (double longitude))))

(defn- viewer-role-label
  [role]
  (case role
    :founder "Founder"
    (:admin :member) "Already a member"
    nil))

(defn- member-role-label
  [role]
  (case role
    :founder "Founder"
    :admin "Admin"
    "Member"))

(defn- member-role-classes
  [role]
  (case role
    :founder founder-pill-classes
    :admin admin-pill-classes
    member-pill-classes))

(defn- top-bar
  [{:keys [back-href]}]
  [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-3"]}
   [:a {:href (or back-href "/connect") :class back-link-classes}
    (layout/icon ["text-lg"] "arrow_back")
    "Back to Connect"]])

(defn- role-badge
  [{:keys [viewer-role]}]
  (when-let [label (viewer-role-label viewer-role)]
    [:span {:id "group-viewer-role"
            :data-role (name viewer-role)
            :class role-badge-classes}
     label]))

(defn- deleted-badge
  [{:keys [group]}]
  (when (:deleted? group)
    [:span {:id "group-deleted-badge" :class deleted-badge-classes}
     "Group deleted"]))

(defn- action-button
  [icon-name label classes]
  [:button {:type "submit" :class classes}
   (layout/icon ["text-base"] icon-name)
   [:span label]])

(defn- banner-actions
  [{:keys [edit-href can-leave? leave-href signed-in? request-join?
           join-request? request-join-href
           invitation? accept-invitation-href decline-invitation-href
           login-href]}]
  [:div {:class ["flex" "flex-col" "items-stretch" "shrink-0" "w-full"
                 "gap-2.5" "sm:flex-row" "sm:items-center" "sm:w-auto"]}
   (when edit-href
     [:a {:href edit-href :class edit-action-classes}
      (layout/icon ["text-base"] "edit")
      [:span "Edit Group"]])
   (when can-leave?
     [:form {:method "post" :action leave-href
             :class ["w-full" "sm:w-auto"]}
      (action-button "logout" "Leave the group" leave-action-classes)])
   (cond
     (not signed-in?)
     [:a {:href login-href :class full-width-edit-action-classes}
      (layout/icon ["text-base"] "person_add")
      [:span "Request to join"]]

     invitation?
     (list
      [:form {:method "post" :action accept-invitation-href
              :class ["w-full" "sm:w-auto"]}
       (action-button "check" "Accept invitation to join" edit-action-classes)]
      [:form {:method "post" :action decline-invitation-href
              :class ["w-full" "sm:w-auto"]}
       (action-button "close" "Decline" secondary-action-classes)])

     (and request-join? join-request?)
     [:span {:class full-width-pending-action-classes
             :aria-disabled "true"}
      (layout/icon ["text-base"] "schedule")
      [:span "Request sent"]]

     request-join?
     [:form {:method "post" :action request-join-href
             :class ["w-full" "sm:w-auto"]}
      (action-button "person_add" "Request to join" edit-action-classes)])])

(defn- identity-banner
  [{:keys [group location country-name] :as model}]
  (let [label (location-label location country-name)]
    [:section {:class banner-classes}
     [:div {:class ["flex" "flex-col" "sm:flex-row" "sm:items-center"
                    "justify-between" "gap-5"]}
      [:div {:class ["flex" "flex-col" "sm:flex-row" "sm:items-center"
                     "gap-5" "min-w-0"]}
       [:img {:src (:avatar-url group)
              :alt (:name group)
              :class group-avatar-classes}]
       [:div {:class ["min-w-0" "space-y-2"]}
        [:div {:class ["flex" "flex-wrap" "items-center" "gap-2.5"]}
         [:h1 {:class ["font-headline" "text-headline-md" "text-text-primary"
                       "text-balance" "sm:text-headline-lg"]}
          (:name group)]
         (deleted-badge model)
         (role-badge model)]
        [:div {:class ["flex" "flex-wrap" "items-center" "gap-x-4" "gap-y-1"
                       "font-label" "text-label-sm" "text-on-surface-variant"]}
         [:span {:class ["inline-flex" "items-center" "gap-1" "text-secondary"
                         "tabular-nums"]}
          (layout/icon ["text-base"] "group")
          [:span (member-label (:member-count group))]]
         (when label
           [:span {:class ["inline-flex" "items-center" "gap-1"]}
            (layout/icon ["text-base" "text-primary-fixed"] "location_on")
            [:span label]])]]]
      (banner-actions model)]]))

(defn- about-section
  [{:keys [group has-map?]}]
  [:section {:class (if has-map?
                      about-with-map-classes
                      about-full-width-classes)}
   [:h2 {:class ["font-headline" "text-headline-sm" "text-text-primary"]}
    "About this group"]
   (if (str/blank? (:description group))
     [:p {:class ["font-body" "text-body-sm" "text-text-muted"]}
      "This group has not added a description yet."]
     [:div {:class ["space-y-3" "font-body" "text-body-md"
                    "text-on-surface-variant" "text-pretty"]}
      (render-safe-markdown (:description group))])])

(defn- map-section
  [{:keys [group location country-name]}]
  (when-let [coordinates (coordinates-label location)]
    [:section {:class map-section-classes}
     [:div {:id "group-view-map"
            :class map-classes
            :aria-label (str "Location map for " (:name group))
            :data-lat (str (:latitude location))
            :data-lng (str (:longitude location))
            :data-title (:name group)
            :data-subtitle (or (location-label location country-name) "")
            :data-effect "window.GaltLocationMap && window.GaltLocationMap.initView(el)"}]
     [:div {:class coordinates-badge-classes}
      (layout/icon ["text-sm" "text-primary-fixed"] "my_location")
      [:span {:class ["font-label" "text-label-xs" "text-secondary"
                      "tabular-nums"]}
       coordinates]]]))

(defn- middle-split
  [model]
  [:div {:class ["grid" "grid-cols-1" "items-stretch" "gap-6"
                 "lg:grid-cols-12"]}
   (about-section model)
   (map-section model)])

(defn- event-tab
  [filter-key label active?]
  (let [selected? (str "$eventFilter === '" filter-key "'")]
    [:button {:type "button"
              :data-on:click (str "$eventFilter = '" filter-key "'")
              :data-attr:aria-pressed (str selected? " ? 'true' : 'false'")
              :data-class:bg-primary selected?
              :data-class:text-on-primary selected?
              :data-class:text-text-muted (str "!(" selected? ")")
              :class (if active? tab-active-classes tab-inactive-classes)}
     label]))

(defn- event-pill
  [{:keys [upcoming?]}]
  [:span {:class (if upcoming? upcoming-pill-classes past-pill-classes)}
   (if upcoming? "Upcoming" "Past")])

(defn- event-card
  [{:keys [href name start-time picture-url location-label upcoming?]}]
  [:a {:href href
       :data-event-status (if upcoming? "upcoming" "past")
       :data-show "$eventFilter === 'all' || $eventFilter === el.dataset.eventStatus"
       :class event-card-classes}
   [:img {:src picture-url :alt name :class event-image-classes}]
   [:div {:class ["min-w-0" "flex-1" "space-y-1"]}
    [:div {:class ["flex" "items-center" "justify-between" "gap-2"]}
     (event-pill {:upcoming? upcoming?})]
    [:h3 {:class ["font-body" "text-body-sm" "font-semibold" "text-text-primary"
                  "group-hover:text-primary-fixed" "transition-colors"
                  "leading-snug"]}
     name]
    [:p {:class ["font-label" "text-label-xs" "text-secondary" "tabular-nums"]}
     (event-date start-time)]
    (when-not (str/blank? location-label)
      [:p {:class ["font-body" "text-body-sm" "text-on-surface-variant"
                   "truncate"]}
       location-label])]])

(defn- events-section
  [{:keys [events event-counts]}]
  (let [{:keys [all upcoming past]} event-counts]
    [:section {:class section-classes}
     [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-3"]}
      [:h2 {:class ["font-headline" "text-headline-sm" "text-text-primary"]}
       "Group Events"]
      [:div {:role "group" :aria-label "Event timeframe" :class tab-track-classes}
       (event-tab "all" (str "All (" all ")") true)
       (event-tab "upcoming" (str "Upcoming (" upcoming ")") false)
       (event-tab "past" (str "Past (" past ")") false)]]
     (if (seq events)
       [:div {:class events-grid-classes}
        (map event-card events)]
       [:p {:class ["py-6" "text-center" "font-body" "text-body-sm"
                    "text-text-muted"]}
        "This group has no events yet."])]))

(defn- member-search
  [member]
  (str/lower-case (str (:name member) " " (:handle-label member))))

(defn- user-identity
  [{:keys [href name handle-label avatar-url]}]
  [:a {:href href :class ["flex" "items-center" "gap-3" "min-w-0" "group"]}
   [:img {:src avatar-url :alt name :class member-avatar-classes}]
   [:div {:class ["min-w-0"]}
    [:span {:class ["block" "truncate" "font-body" "text-body-sm" "font-semibold"
                    "text-text-primary" "transition-colors"
                    "group-hover:text-primary-fixed"]}
     name]
    (when-not (str/blank? handle-label)
      [:span {:class ["block" "truncate" "font-label" "text-label-xs"
                      "text-secondary"]}
       handle-label])]])

(defn- member-card
  [{:keys [role removable? remove-action name] :as member}]
  [:div {:class member-card-classes
         :data-member-search (member-search member)
         :data-show "$membersFilter.trim() === '' || el.dataset.memberSearch.includes($membersFilter.trim().toLowerCase())"}
   (user-identity member)
   [:div {:class ["flex" "items-center" "gap-2" "shrink-0"]}
    [:span {:class (member-role-classes role)}
     (member-role-label role)]
    (when removable?
      [:form {:method "post" :action remove-action}
       [:button {:type "submit"
                 :class remove-action-classes
                 :aria-label (str "Remove " name " from the group")}
        "Remove"]])]])

(defn- no-matching-members
  [members]
  [:p {:class ["hidden" "py-6" "text-center" "font-body" "text-body-sm"
               "text-text-muted"]
       :data-members (json/generate-string (mapv member-search members))
       :data-class:hidden "JSON.parse(el.dataset.members || '[]').some(s => s.includes($membersFilter.trim().toLowerCase()))"}
   "No matching members found."])

(defn- members-section
  [{:keys [members]}]
  [:section {:class section-classes}
   [:div {:class ["flex" "flex-col" "sm:flex-row" "sm:items-center"
                  "justify-between" "gap-3"]}
    [:div {:class ["flex" "items-center" "gap-2.5"]}
     [:h2 {:class ["font-headline" "text-headline-sm" "text-text-primary"]}
      "Members"]
     [:span {:class member-count-badge-classes} (count members)]]
    (when (seq members)
      [:div {:class search-box-classes}
       (layout/icon ["text-base" "text-outline" "shrink-0"] "search")
       [:input {:id "group-member-filter"
                :type "text"
                :placeholder "Filter members..."
                :aria-label "Filter members by name or handle"
                :data-bind:members-filter ""
                :class search-input-classes}]])]
   (if (seq members)
     (list
       [:div {:class members-grid-classes}
        (map member-card members)]
       (no-matching-members members))
     [:p {:class ["py-6" "text-center" "font-body" "text-body-sm"
                  "text-text-muted"]}
      "This group has no members yet."])])

(defn- join-request-card
  [{:keys [name approve-action decline-action] :as request}]
  [:div {:class member-card-classes}
   (user-identity request)
   [:div {:class ["flex" "items-center" "gap-2" "shrink-0"]}
    [:form {:method "post" :action approve-action}
     [:button {:type "submit"
               :class approve-action-classes
               :aria-label (str "Approve " name " to join the group")}
      "Approve"]]
    [:form {:method "post" :action decline-action}
     [:button {:type "submit"
               :class decline-action-classes
               :aria-label (str "Decline " name " from joining the group")}
      "Decline"]]]])

(defn- join-requests-section
  [{:keys [join-requests]}]
  [:section {:class section-classes}
   [:div {:class ["flex" "flex-wrap" "items-center" "justify-between" "gap-3"]}
    [:div {:class ["flex" "items-center" "gap-2.5"]}
     [:h2 {:class ["font-headline" "text-headline-sm" "text-text-primary"]}
      "Join requests"]
     [:span {:class member-count-badge-classes} (count join-requests)]]]
   (if (seq join-requests)
     [:div {:class members-grid-classes}
      (map join-request-card join-requests)]
     [:p {:class ["py-6" "text-center" "font-body" "text-body-sm"
                  "text-text-muted"]}
      "No pending join requests."])])

(defn- invite-search-form
  [{:keys [group-href invite-query]}]
  [:form {:method "get"
          :action group-href
          :role "search"
          :class ["flex" "flex-col" "sm:flex-row" "gap-2" "w-full" "sm:w-auto"]}
   [:div {:class search-box-classes}
    (layout/icon ["text-base" "text-outline" "shrink-0"] "person_search")
    [:input {:id "group-invite-search"
             :type "search"
             :name "invite-query"
             :value invite-query
             :placeholder "Search users by name or @handle..."
             :aria-label "Search Users to invite by name or Handle"
             :class search-input-classes}]]
   [:button {:type "submit" :class secondary-action-classes} "Search"]])

(defn- invite-candidate-card
  [{:keys [id name invited? invite-action invite-query] :as candidate}]
  [:div {:class member-card-classes
         :data-invite-candidate (str id)}
   (user-identity candidate)
   [:div {:class ["flex" "items-center" "gap-2" "shrink-0"]}
    (if invited?
      [:span {:class full-width-pending-action-classes
              :aria-disabled "true"}
       "Invited"]
      [:form {:method "post" :action invite-action}
       [:input {:type "hidden" :name "user-id" :value (str id)}]
       [:input {:type "hidden" :name "invite-query" :value invite-query}]
       [:button {:type "submit"
                 :class invite-action-classes
                 :aria-label (str "Invite " name " to the group")}
        "Invite"]])]])

(defn- invite-members-section
  [{:keys [invite-candidates invite-query] :as model}]
  [:section {:class section-classes}
   [:div {:class ["flex" "flex-col" "sm:flex-row" "sm:items-center"
                  "justify-between" "gap-3"]}
    [:div {:class ["space-y-1"]}
     [:h2 {:class ["font-headline" "text-headline-sm" "text-text-primary"]}
      "Invite members"]
     [:p {:class ["font-body" "text-body-sm" "text-on-surface-variant"]}
      "Search GALT users who are not yet in this group and send an invitation."]]
    (invite-search-form model)]
   (cond
     (str/blank? invite-query)
     [:p {:class ["py-6" "text-center" "font-body" "text-body-sm"
                  "text-text-muted"]}
      "Search by name or @handle to find Users to invite."]

     (seq invite-candidates)
     [:div {:class members-grid-classes}
      (map #(invite-candidate-card (assoc % :invite-query invite-query))
           invite-candidates)]

     :else
     [:p {:class ["py-6" "text-center" "font-body" "text-body-sm"
                  "text-text-muted"]}
      "No matching non-members found."])])

(defn present
  "The Group View: Identity Banner, About + Location Map, Group Events, Join
  requests and invitations for Founders and Admins, and Members. Posts are
  deliberately absent from this page."
  [model]
  [:div {:class page-classes
         :data-signals (json/generate-string {:membersFilter ""
                                              :eventFilter "all"})}
   (top-bar model)
   (identity-banner model)
   (middle-split model)
   (events-section model)
   (when (:manage-join-requests? model)
     (join-requests-section model))
   (when (:manage-invitations? model)
     (invite-members-section model))
   (members-section model)])

(defn present-error
  [status message]
  [:div {:class ["max-w-4xl" "mx-auto" "px-4" "sm:px-6" "lg:px-8" "py-16"]}
   [:section {:class ["rounded-xl" "bg-surface-container-low" "border"
                      "border-border" "p-8" "space-y-4"]}
    [:p {:class ["font-label" "text-label-sm" "uppercase" "tracking-wider"
                 "text-text-muted"]}
     (str "Error " status)]
    [:h1 {:class ["font-headline" "text-headline-lg" "text-text-primary"]}
     message]
    [:a {:href "/connect"
         :class ["inline-flex" "items-center" "gap-2" "text-secondary"
                 "hover:text-primary-fixed" "transition-colors"
                 "font-label" "text-label-sm" "uppercase" "tracking-wider"]}
     (layout/icon ["text-base"] "arrow_back")
     [:span "Back to Connect"]]]])
