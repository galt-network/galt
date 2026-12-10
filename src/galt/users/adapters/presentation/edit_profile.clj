(ns galt.users.adapters.presentation.edit-profile
  (:require
    [clojure.string :as str]
    [galt.core.views.new-layout :as layout]
    [galt.locations.adapters.presentation :as location-views]))

(defn hidden-form-method
  [method]
  (let [allowed-methods #{"GET" "PUT" "POST" "DELETE" "PATCH"}
        normalized-method (str/upper-case (name (or method :post)))]
    (if (allowed-methods normalized-method)
      [:input {:type "hidden" :name "_method" :value normalized-method}]
      (throw (Exception. (str "Unrecognized form method: " method))))))

(def ^:private label-classes
  ["font-label" "text-label-sm" "uppercase" "text-on-surface-variant"])

(def ^:private input-classes
  ["w-full" "px-3.5" "py-2.5" "rounded" "bg-surface-container-lowest" "border"
   "border-border-subtle" "font-body" "text-body-md" "text-on-surface"
   "placeholder:text-text-muted" "focus:border-primary" "focus:outline-none"])

(def ^:private hint-classes
  ["font-body" "text-body-sm" "text-text-muted"])

(defn- field
  [{:keys [id name label value hint]}]
  [:div {:class ["flex" "flex-col" "gap-1.5"]}
   [:label {:class label-classes :for id} label]
   [:input {:id id :type "text" :name name :value value :class input-classes}]
   (when hint [:p {:class hint-classes} hint])])

(defn present
  [{:keys [form countries user location return-to skip-url]}]
  [:div {:class ["flex" "justify-center" "px-4" "py-10" "sm:px-6" "sm:py-16"]}
   [:section {:class ["w-full" "max-w-2xl" "p-6" "sm:p-10" "bg-surface-container-low" "border"
                      "border-border" "rounded-xl" "shadow-xl"]}
    [:div {:class ["flex" "flex-col" "gap-1.5" "pb-6"]}
     [:span {:class ["font-label" "text-label-sm" "uppercase" "text-primary-fixed"]}
      "Optional Step"]
     [:h1 {:class ["font-headline" "text-headline-lg" "text-text-primary"]}
      "Add a display name?"]
     [:p {:class ["font-body" "text-body-md" "text-on-surface-variant"]}
      "Personalize how you appear in discussions and study cohorts."]]
    [:form
     {:id "user-form"
      :class ["flex" "flex-col" "gap-5"]
      :enctype "multipart/form-data"
      :action (:action-target form)
      :method "POST"
      :data-signals:files "[]"
      :onkeydown "if (event.keyCode === 13 && event.target.type !== 'textarea') { event.preventDefault(); }"}
     (hidden-form-method (:action-method form))
     [:input {:type "hidden" :name "uploaded-url" :data-attr:value "$uploaded-url"}]
     [:div {:class ["flex" "items-center" "gap-4"]}
      [:div {:class ["relative" "w-16" "h-16" "shrink-0" "overflow-hidden" "rounded-full"
                     "flex" "items-center" "justify-center" "border" "border-border"
                     "bg-surface-container" "text-primary-fixed"]}
       (layout/icon ["text-[32px]"] "person")
       [:img {:id "user-avatar"
              :class ["absolute" "inset-0" "w-full" "h-full" "object-cover"]
              :src (or (:avatar user) "/assets/images/avatar-128x128.png")
              :alt ""
              :data-attr:src "$uploaded-url"
              :data-show "$uploaded-url"
              :data-init__delay.500ms (str "$uploaded-url = '" (:avatar user) "'")}]]
      [:div {:class ["flex" "flex-col" "gap-1.5"]}
       [:label {:class (conj layout/secondary-button-classes "self-start" "cursor-pointer"
                            "focus-within:ring-2" "focus-within:ring-primary")}
        (layout/icon ["text-[18px]"] "upload")
        "Upload Avatar"
        [:input {:type "file" :class ["sr-only"] :name "uploaded-file" :data-bind "files"
                 :data-on:change "$files && @post('/files', {contentType: 'form'})"}]]
       [:span {:class hint-classes} "Square JPG or PNG, optional"]]]
     (field {:id "user-name" :name "user-name" :label "Name (optional)" :value (:name user)
             :hint "Will be shown in the content (posts, messages, etc.)"})
     (field {:id "user-slug" :name "user-slug" :label "Slug" :value (:slug user)
             :hint "Will be used in URL-s (e.g. human readable link to your profile galt.is/m/<slug>), links and to find you"})
     [:div (when location
             {:data-init__delay.500ms
              (str "if (window.galtMoveMarker) { galtMoveMarker(" (:latitude location) "," (:longitude location) ") }")})
      [:div {:class ["flex" "flex-col" "gap-1.5"]}
       [:span {:class label-classes} "Location"]
       (location-views/searchable-map {:countries countries
                                       :location location
                                       :output-params
                                       {:city-id "city-id"
                                        :country-code "country-code"
                                        :location-name "location-name"
                                        :latitude "latitude"
                                        :longitude "longitude"}})]
      [:p {:class hint-classes}
       "Your location is shown with your name on the Connect map."]]
     [:div {:class ["flex" "flex-col" "gap-1.5"]}
      [:label {:class label-classes :for "user-description"} "Profile description"]
      [:textarea {:id "user-description" :name "user-description"
                  :class (conj input-classes "resize-y")}
       (:description user)]
      [:p {:class hint-classes} "Can use Markdown"]]
     (when return-to
       [:input {:type "hidden" :name "return_to" :value return-to}])
     [:div {:class ["flex" "flex-col" "sm:flex-row-reverse" "gap-3" "pt-2"]}
      [:button {:type "submit" :class (conj layout/primary-button-classes "flex-1" "cursor-pointer")}
       (:action-name form)]
      (when skip-url
        [:a {:href skip-url :class (conj layout/secondary-button-classes "flex-1")}
         "Skip for now"])]]]])
