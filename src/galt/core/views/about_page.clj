(ns galt.core.views.about-page)

(def ^:private contributors
  [{:name "Alice Satoshi" :role "Curriculum lead"}
   {:name "Bob Hayek" :role "Community and events"}
   {:name "Charlie Mises" :role "Engineering"}])

(def ^:private section-classes
  ["space-y-4"])

(defn page
  []
  [:div {:class ["max-w-4xl" "space-y-12" "py-8"]}
   [:section {:class ["space-y-4"]}
    [:p {:class ["font-label-sm" "text-label-sm" "uppercase" "tracking-widest" "text-primary-fixed"]}
     "About"]
    [:h1 {:class ["font-headline-lg" "text-headline-lg" "text-text-primary"]}
     "A school for sovereign minds"]
    [:p {:class ["font-body-md" "text-body-md" "text-on-surface-variant" "max-w-2xl"]}
     "GALT is a decentralized learning network for sound money, Austrian economics, legal theory and the ideas behind a free society. Lessons, events and community projects live in one place, shaped by the people who use them."]]
   [:section {:class section-classes}
    [:h2 {:class ["font-headline-sm" "text-headline-sm" "text-text-primary"]}
     "Who is behind it"]
    (into [:div {:class ["grid" "gap-4" "sm:grid-cols-3"]}]
          (map (fn [{:keys [name role]}]
                 [:div {:class ["rounded-xl" "border" "border-border-gold/30" "bg-surface-container" "p-5"]}
                  [:p {:class ["font-label-md" "text-label-md" "text-text-primary"]} name]
                  [:p {:class ["font-label-sm" "text-label-sm" "uppercase" "tracking-wide" "text-text-muted"]} role]])
               contributors))]
   [:section {:class section-classes}
    [:h2 {:class ["font-headline-sm" "text-headline-sm" "text-text-primary"]}
     "Get in touch"]
    [:p {:class ["font-body-md" "text-body-md" "text-on-surface-variant"]}
     "Write to "
     [:a {:class ["text-primary-fixed" "hover:underline"] :href "mailto:hello@galt.example"}
      "hello@galt.example"]
     " or meet the community on the Connect page."]
    [:a {:class ["inline-flex" "items-center" "gap-2" "rounded-full" "border"
                 "border-border-gold/40" "bg-surface-container" "px-5" "py-2"
                 "font-label-sm" "text-label-sm" "uppercase" "tracking-widest" "text-primary-fixed"
                 "hover:bg-surface-container-high" "transition-colors"]
     :href "/connect"}
     [:span {:class ["material-symbols-outlined" "text-[16px]"]} "hub"]
     "Connect"]]])
