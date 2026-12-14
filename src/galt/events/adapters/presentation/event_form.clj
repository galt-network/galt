(ns galt.events.adapters.presentation.event-form
  (:require
   [cheshire.core :as json]
   [clojure.string :as str]
   [galt.core.views.new-layout :as layout]
   [galt.locations.adapters.picker :as location-picker]
   [galt.shared.translation :as translation]))

(def ^:private upload-form-id "event-picture-upload-form")

(def ^:private card-classes
  ["rounded-xl" "bg-surface-container-low" "border" "border-border" "p-5" "sm:p-6" "space-y-5"])

(def ^:private label-classes
  ["block" "font-label" "text-label-sm" "uppercase" "tracking-wider" "text-on-surface-variant"])

(def ^:private input-classes
  ["w-full" "px-3.5" "py-2.5" "rounded" "bg-surface-container-lowest"
   "border" "border-border-subtle" "focus:border-primary" "focus:outline-none"
   "font-body" "text-body-md" "text-on-surface" "placeholder:text-text-muted"
   "transition-colors"])

(def ^:private error-text-classes
  ["font-body" "text-body-sm" "text-status-error"])

(def ^:private primary-button-classes
  ["inline-flex" "items-center" "justify-center" "gap-2" "px-5" "py-2.5" "rounded-lg"
   "bg-primary" "hover:bg-primary-fixed" "text-on-primary"
   "font-label" "text-label-sm" "font-bold" "uppercase" "tracking-wider"
   "transition-colors" "cursor-pointer"])

(def ^:private secondary-button-classes
  ["inline-flex" "items-center" "justify-center" "gap-2" "px-4" "py-2.5" "rounded-lg"
   "bg-surface-container-high" "hover:bg-surface-container-highest"
   "border" "border-border" "text-text-primary"
   "font-label" "text-label-sm" "uppercase" "tracking-wider"
   "transition-colors" "cursor-pointer"])

(defn- field-error
  [translator locale errors k]
  (when-let [err (get errors k)]
    [:p {:class error-text-classes} (translation/translate-error translator locale err)]))

(defn- picture-section
  [t {:keys [values default-picture-url]}]
  (let [picture-url (or (:picture-url values) "")
        preview-src (if (str/blank? picture-url) default-picture-url picture-url)]
    [:div {:class ["lg:col-span-5" "space-y-2"]}
     [:span {:class label-classes} (t :events/picture)]
     [:div {:class ["relative" "h-48" "sm:h-52" "w-full" "rounded-lg" "overflow-hidden"
                    "bg-surface-container-lowest" "border" "border-border-subtle"]}
      [:img {:id "event-picture-preview"
             :src preview-src
             :data-attr:src (str "$eventPictureUrl || " (json/generate-string default-picture-url))
             :alt (t :events/picture-preview-alt)
             :class ["w-full" "h-full" "object-cover"]}]
      [:button {:type "button"
                :id "remove-event-picture"
                :aria-label (t :events/remove-picture)
                :title (t :events/remove-picture)
                :data-show "$eventPictureUrl !== ''"
                :data-on:click "$eventPictureUrl = ''; const inp = document.getElementById('event-picture-input'); if (inp) inp.value = ''"
                :class ["absolute" "top-2.5" "right-2.5" "p-2" "rounded-lg"
                        "bg-surface-container-lowest/90" "hover:bg-surface-container-high"
                        "border" "border-border" "text-status-error"
                        "transition-colors" "cursor-pointer"]}
       (layout/icon ["text-[18px]"] "delete")]]
     [:div {:class ["flex" "items-center" "justify-between" "gap-2"]}
      [:label {:class (into secondary-button-classes ["w-full" "py-2"])}
       (layout/icon ["text-[17px]" "text-primary-fixed"] "upload")
       [:span (t :events/upload-picture)]
       [:input {:id "event-picture-input"
                :type "file"
                :name "uploaded-file"
                :form upload-form-id
                :accept "image/*"
                :data-indicator:picture-uploading ""
                :data-on:change (str "el.files && el.files.length && @post('/files?module=events&as=eventPictureUrl', "
                                     "{contentType: 'form', selector: '#" upload-form-id "'})")
                :class ["sr-only"]}]]]
     [:p {:class ["font-label" "text-label-xs" "text-text-muted"]
          :data-show "$pictureUploading"}
      (t :events/uploading-picture)]
     [:input {:type "hidden"
              :name "uploaded-url"
              :value picture-url
              :data-attr:value "$eventPictureUrl"}]]))

(defn- group-picker
  [t translator locale {:keys [groups values errors selected-group]}]
  (let [none-label (t :events/none-personal)
        none-js (json/generate-string none-label)
        none-lower-js (json/generate-string (str/lower-case none-label))]
    [:div {:class ["pt-4" "border-t" "border-border-subtle" "space-y-2"]}
     [:div {:class ["flex" "items-center" "justify-between" "gap-2"]}
      [:span {:class label-classes} (t :events/group-optional)]
      [:button {:type "button"
                :data-show "$selectedGroupId !== ''"
                :data-on:click (str "$selectedGroupId = ''; $selectedGroupName = " none-js "; $selectedGroupAvatar = ''; $groupDropdownOpen = false; $groupSearch = ''")
                :class ["font-label" "text-label-xs" "uppercase" "tracking-wider"
                        "text-text-muted" "hover:text-primary-fixed" "transition-colors" "cursor-pointer"]}
       (t :events/clear)]]
     [:input {:type "hidden"
              :name "group-id"
              :value (or (:group-id values) "")
              :data-attr:value "$selectedGroupId"}]
     [:div {:class ["relative"]
            :data-on:click__outside "$groupDropdownOpen = false"}
      [:button {:type "button"
                :id "group-picker-trigger"
                :aria-haspopup "listbox"
                :data-on:click "$groupDropdownOpen = !$groupDropdownOpen"
                :class ["w-full" "flex" "items-center" "justify-between" "gap-3"
                        "px-3.5" "py-2.5" "rounded" "bg-surface-container-lowest"
                        "border" "border-border-subtle" "hover:border-primary"
                        "text-left" "transition-colors" "cursor-pointer"]}
       [:span {:class ["flex" "items-center" "gap-2.5" "min-w-0"]}
        [:img {:src (or (:avatar-url selected-group) "")
               :alt ""
               :data-show "$selectedGroupAvatar !== ''"
               :data-attr:src "$selectedGroupAvatar"
               :class ["w-6" "h-6" "rounded-full" "object-cover" "border" "border-border-subtle" "shrink-0"]}]
        [:span {:data-show "$selectedGroupAvatar === ''"
                :class ["inline-flex" "items-center" "justify-center" "w-6" "h-6" "rounded-full"
                        "bg-surface-container" "text-text-muted" "shrink-0"]}
         (layout/icon ["text-[15px]"] "person")]
        [:span {:class ["font-body" "text-body-md" "text-on-surface" "truncate"]
                :data-text "$selectedGroupName"}
         (or (:name selected-group) none-label)]]
       (layout/icon ["text-[20px]" "text-text-muted" "shrink-0"] "expand_more")]
      [:div {:id "group-picker-menu"
             :role "listbox"
             :data-show "$groupDropdownOpen"
             :class ["absolute" "top-full" "left-0" "right-0" "z-30" "mt-1.5"
                     "rounded-xl" "bg-surface-container" "border" "border-border-gold"
                     "shadow-[0_4px_24px_rgba(0,0,0,0.6)]" "p-2" "space-y-2"]}
       [:div {:class ["flex" "items-center" "gap-2" "px-3" "py-2" "rounded-lg"
                      "bg-surface-container-lowest" "border" "border-border-subtle"]}
        (layout/icon ["text-[16px]" "text-outline"] "search")
        [:input {:type "text"
                 :autocomplete "off"
                 :placeholder (t :events/search-groups-placeholder)
                 :data-bind:group-search ""
                 :class ["w-full" "bg-transparent" "border-0" "p-0"
                         "font-body" "text-body-sm" "text-on-surface"
                         "placeholder:text-text-muted" "focus:outline-none"]}]]
       [:div {:class ["max-h-52" "overflow-y-auto" "space-y-1"]}
        [:button {:type "button"
                  :role "option"
                  :data-show (str "$groupSearch === '' || " none-lower-js ".includes($groupSearch.toLowerCase())")
                  :data-on:click (str "$selectedGroupId = ''; $selectedGroupName = " none-js "; $selectedGroupAvatar = ''; $groupDropdownOpen = false; $groupSearch = ''")
                  :class ["w-full" "flex" "items-center" "justify-between" "gap-2.5"
                          "px-3" "py-2" "rounded-lg" "hover:bg-surface-container-high"
                          "data-[selected=true]:bg-surface-container"
                          "text-left" "transition-colors" "cursor-pointer"]
                  :data-attr:data-selected "$selectedGroupId === '' ? 'true' : 'false'"}
         [:span {:class ["flex" "items-center" "gap-2.5" "min-w-0"]}
          [:span {:class ["inline-flex" "items-center" "justify-center" "w-6" "h-6" "rounded-full"
                          "bg-surface-container-highest" "text-text-muted" "shrink-0"]}
           (layout/icon ["text-[14px]"] "block")]
          [:span {:class ["font-body" "text-body-sm" "text-on-surface-variant" "truncate"]}
           none-label]]
         [:span {:data-show "$selectedGroupId === ''" :class ["text-primary-fixed"]}
          (layout/icon ["text-[18px]"] "check")]]
        (for [{:keys [id name avatar-url]} groups]
          (let [id-js (json/generate-string id)
                name-js (json/generate-string name)
                avatar-js (json/generate-string avatar-url)
                lower-js (json/generate-string (str/lower-case name))]
            [:button {:type "button"
                      :role "option"
                      :data-show (str "$groupSearch === '' || " lower-js ".includes($groupSearch.toLowerCase())")
                      :data-on:click (str "$selectedGroupId = " id-js
                                          "; $selectedGroupName = " name-js
                                          "; $selectedGroupAvatar = " avatar-js
                                          "; $groupDropdownOpen = false; $groupSearch = ''")
                      :class ["w-full" "flex" "items-center" "justify-between" "gap-2.5"
                              "px-3" "py-2" "rounded-lg" "hover:bg-surface-container-high"
                              "data-[selected=true]:bg-surface-container"
                              "text-left" "transition-colors" "cursor-pointer"]
                      :data-attr:data-selected (str "$selectedGroupId === " id-js " ? 'true' : 'false'")}
             [:span {:class ["flex" "items-center" "gap-2.5" "min-w-0"]}
              [:img {:src avatar-url
                     :alt name
                     :class ["w-6" "h-6" "rounded-full" "object-cover" "border" "border-border-gold" "shrink-0"]}]
              [:span {:class ["font-body" "text-body-sm" "text-text-primary" "truncate"]} name]]
             [:span {:data-show (str "$selectedGroupId === " id-js) :class ["text-primary-fixed"]}
              (layout/icon ["text-[18px]"] "check")]]))]]]
     (field-error translator locale errors :group-id)]))

(defn- core-details-card
  [t translator locale {:keys [values errors] :as model}]
  [:section {:class (conj card-classes "relative" "z-20")}
   [:div {:class ["grid" "grid-cols-1" "lg:grid-cols-12" "gap-6"]}
    [:div {:class ["lg:col-span-7" "space-y-4"]}
     [:div {:class ["space-y-1.5"]}
      [:label {:for "event-name" :class label-classes} (t :events/event-name)]
      [:input {:id "event-name"
               :type "text"
               :name "name"
               :required true
               :value (:name values)
               :placeholder (t :events/event-name-placeholder)
               :class input-classes}]
      (field-error translator locale errors :name)]
     [:div {:class ["space-y-1.5"]}
      [:div {:class ["flex" "items-center" "justify-between" "gap-2"]}
       [:label {:for "event-description" :class label-classes} (t :events/description)]
       [:span {:class ["px-2" "py-0.5" "rounded" "bg-surface-container" "border" "border-border-subtle"
                       "font-label" "text-label-xs" "text-text-muted"]}
        (t :events/markdown)]]
      [:textarea {:id "event-description"
                  :name "description"
                  :rows 7
                  :required true
                  :placeholder (t :events/description-placeholder)
                  :class (conj input-classes "resize-y")}
       (:description values)]
      (field-error translator locale errors :description)]]
    (picture-section t model)]
   (group-picker t translator locale model)])

(defn- format-button
  [fmt icon-name label]
  (let [fmt-js (json/generate-string fmt)
        active-str (str "$eventType === " fmt-js " ? 'true' : 'false'")]
    [:button {:type "button"
              :role "radio"
              :data-attr:aria-checked active-str
              :data-attr:data-active active-str
              :data-on:click (str "$eventType = " fmt-js)
              :class ["flex-1" "inline-flex" "items-center" "justify-center" "gap-2"
                      "px-4" "py-2.5" "rounded-lg" "border"
                      "data-[active=false]:border-border-subtle"
                      "data-[active=false]:bg-surface-container-lowest"
                      "data-[active=false]:text-on-surface-variant"
                      "data-[active=true]:bg-primary-container"
                      "data-[active=true]:border-border-gold"
                      "data-[active=true]:text-on-primary-container"
                      "font-label" "text-label-sm" "uppercase" "tracking-wider"
                      "transition-colors" "cursor-pointer"]}
     (layout/icon ["text-[18px]"] icon-name)
     label]))

(defn- format-and-location-section
  [t translator locale {:keys [countries values errors]}]
  [:section {:class (conj card-classes "relative" "z-10")}
   [:div {:class ["space-y-2"]}
    [:span {:class label-classes} (t :events/event-format)]
    [:input {:type "hidden"
             :name "type"
             :value (or (not-empty (:type values)) "live")
             :data-attr:value "$eventType"}]
    [:div {:role "radiogroup"
           :aria-label (t :events/event-format)
           :class ["grid" "grid-cols-2" "gap-3" "max-w-md"]}
     (format-button "live" "location_on" (t :events/format-live))
     (format-button "online" "videocam" (t :events/format-online))]
    (field-error translator locale errors :type)]

   [:div {:id "live-location-fields"
          :data-show "$eventType === 'live'"
          :class ["pt-4" "border-t" "border-border-subtle" "space-y-4"]}
    (location-picker/location-picker
     {:countries countries
      :values values
      :map-id "event-edit-map"
      :map-height-classes ["h-64" "sm:h-72"]
      :translator translator
      :locale locale})]

   [:div {:id "online-join-fields"
          :data-show "$eventType === 'online'"
          :class ["pt-4" "border-t" "border-border-subtle" "space-y-1.5"]}
    [:label {:for "event-join-url" :class label-classes} (t :events/where-to-join)]
    [:div {:class ["relative"]}
     [:span {:class ["pointer-events-none" "absolute" "left-3" "top-1/2" "-translate-y-1/2" "text-text-muted"]}
      (layout/icon ["text-[18px]"] "link")]
     [:input {:id "event-join-url"
              :type "url"
              :name "join-url"
              :value (:join-url values)
              :data-attr:required "$eventType === 'online'"
              :placeholder (t :events/join-url-placeholder)
              :class (into input-classes ["pl-10"])}]]
    [:p {:class ["font-body" "text-body-sm" "text-text-muted"]}
     (t :events/join-url-hint)]
    (field-error translator locale errors :join-url)]])

(defn- schedule-section
  [t translator locale {:keys [values errors]}]
  [:section {:class card-classes}
   [:h2 {:class ["font-headline" "text-headline-sm" "text-text-primary"]}
    (t :events/schedule-heading)]
   [:div {:class ["grid" "grid-cols-1" "sm:grid-cols-3" "gap-4"]}
    [:div {:class ["space-y-1.5"]}
     [:label {:for "event-start-time" :class label-classes} (t :events/start-time)]
     [:input {:id "event-start-time"
              :type "datetime-local"
              :name "start-time"
              :required true
              :value (:start-time values)
              :class input-classes}]
     (field-error translator locale errors :start-time)]
    [:div {:class ["space-y-1.5"]}
     [:label {:for "event-end-time" :class label-classes} (t :events/end-time-optional)]
     [:input {:id "event-end-time"
              :type "datetime-local"
              :name "end-time"
              :value (:end-time values)
              :class input-classes}]
     (field-error translator locale errors :end-time)]
    [:div {:class ["space-y-1.5"]}
     [:label {:for "event-publish-at" :class label-classes} (t :events/publish-at-optional)]
     [:input {:id "event-publish-at"
              :type "datetime-local"
              :name "publish-at"
              :value (:publish-at values)
              :class input-classes}]
     [:p {:class ["font-body" "text-body-sm" "text-text-muted"]}
      (t :events/publish-at-hint)]
     (field-error translator locale errors :publish-at)]]])

(defn present
  [{:keys [page-title back-href back-label action-url http-method submit-label
           values groups errors translator locale] :as model}]
  (let [t (translation/translator-fn translator locale)
        selected-group (first (filter #(= (:id %) (:group-id values)) groups))
        initial-signals (merge {:eventType (or (not-empty (:type values)) "live")
                                :eventPictureUrl (or (:picture-url values) "")
                                :selectedGroupId (or (:group-id values) "")
                                :selectedGroupName (or (:name selected-group) (t :events/none-personal))
                                :selectedGroupAvatar (or (:avatar-url selected-group) "")
                                :groupDropdownOpen false
                                :groupSearch ""}
                               (location-picker/initial-signals values))]
    [:div {:class ["max-w-5xl" "mx-auto" "pt-4" "pb-6" "md:py-6" "space-y-6"]
           :data-signals (json/generate-string initial-signals)}
     [:div {:class ["space-y-2"]}
      [:a {:href back-href
           :class ["inline-flex" "items-center" "gap-1.5" "font-label" "text-label-sm"
                   "uppercase" "tracking-wider" "text-text-muted"
                   "hover:text-primary-fixed" "transition-colors"]}
       (layout/icon ["text-[18px]"] "arrow_back")
       back-label]
      [:h1 {:class ["font-headline" "text-headline-md" "sm:text-headline-lg" "text-text-primary"]}
       page-title]]

     (when (seq errors)
       [:div {:role "alert"
              :class ["flex" "items-start" "gap-2.5" "rounded-lg" "border" "border-status-error/40"
                      "bg-surface-container-low" "px-4" "py-3" "text-status-error"]}
        (layout/icon ["text-[18px]" "shrink-0" "mt-0.5"] "error")
        [:div {:class ["font-body" "text-body-sm" "space-y-0.5"]}
         (for [[_k err] errors]
           [:p (translation/translate-error translator locale err)])]])

     [:form {:method "POST"
             :action action-url
             :class ["space-y-6"]}
      (when (= "PUT" http-method)
        [:input {:type "hidden" :name "_method" :value "PUT"}])
      (core-details-card t translator locale (assoc model :selected-group selected-group))
      (format-and-location-section t translator locale model)
      (schedule-section t translator locale model)
      [:div {:class ["flex" "flex-wrap" "items-center" "justify-end" "gap-3" "pt-2"]}
       [:a {:href back-href :class secondary-button-classes}
        (t :events/cancel)]
       [:button {:type "submit" :class primary-button-classes}
        (layout/icon ["text-[18px]"] "save")
        submit-label]]]

     [:form {:id upload-form-id
             :method "post"
             :enctype "multipart/form-data"}]]))
