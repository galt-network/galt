(ns galt.core.views.about-page
  (:require
    [galt.shared.translation :as translation]))

(def ^:private contributors
  [{:name "Alice Satoshi" :role-key :about/role-curriculum}
   {:name "Bob Hayek" :role-key :about/role-community}
   {:name "Charlie Mises" :role-key :about/role-engineering}])

(def ^:private section-classes
  ["space-y-4"])

(defn page
  ([] (page {}))
  ([opts]
   (let [t (translation/translator-fn opts)]
     [:div {:class ["max-w-4xl" "space-y-12" "py-8"]}
      [:section {:class ["space-y-4"]}
       [:p {:class ["font-label" "text-label-sm" "uppercase" "tracking-widest" "text-primary-fixed"]}
        (t :about/eyebrow)]
       [:h1 {:class ["font-headline" "text-headline-lg" "text-text-primary"]}
        (t :about/headline)]
       [:p {:class ["font-body" "text-body-md" "text-on-surface-variant" "max-w-2xl"]}
        (t :about/intro)]]
      [:section {:class section-classes}
       [:h2 {:class ["font-headline" "text-headline-sm" "text-text-primary"]}
        (t :about/contributors-heading)]
       (into [:div {:class ["grid" "gap-4" "sm:grid-cols-3"]}]
             (map (fn [{:keys [name role-key]}]
                    [:div {:class ["rounded-xl" "border" "border-border-gold/30" "bg-surface-container" "p-5"]}
                     [:p {:class ["font-label" "text-label-md" "text-text-primary"]} name]
                     [:p {:class ["font-label" "text-label-sm" "uppercase" "tracking-wide" "text-text-muted"]}
                      (t role-key)]])
                  contributors))]
      [:section {:class section-classes}
       [:h2 {:class ["font-headline" "text-headline-sm" "text-text-primary"]}
        (t :about/contact-heading)]
       [:p {:class ["font-body" "text-body-md" "text-on-surface-variant"]}
        (t :about/contact-prefix)
        [:a {:class ["text-primary-fixed" "hover:underline"] :href "mailto:hello@galt.example"}
         "hello@galt.example"]
        (t :about/contact-suffix)]
       [:a {:class ["inline-flex" "items-center" "gap-2" "rounded-full" "border"
                    "border-border-gold/40" "bg-surface-container" "px-5" "py-2"
                    "font-label" "text-label-sm" "uppercase" "tracking-widest" "text-primary-fixed"
                    "hover:bg-surface-container-high" "transition-colors"]
            :href "/connect"}
        [:span {:class ["material-symbols-outlined" "text-[16px]"]} "hub"]
        (t :about/connect-cta)]]])))
