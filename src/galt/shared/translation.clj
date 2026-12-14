(ns galt.shared.translation
  (:require
    [clojure.string :as str]
    [galt.shared.translation.en :as en]
    [galt.shared.translation.es :as es]
    [galt.shared.translation.et :as et]
    [tongue.core :as tongue]))

(def supported-locales [:en :es :et])
(def supported-locale-set (set supported-locales))
(def default-locale :en)
(def locale-cookie-name "galt-locale")

(def locale-options
  [{:code :en :label "English" :short-label "EN"}
   {:code :es :label "Español" :short-label "ES"}
   {:code :et :label "Eesti" :short-label "ET"}])

(defn supported-locale?
  [locale]
  (contains? supported-locale-set locale))

(defn normalize-locale
  [raw]
  (when-some [s (cond
                  (keyword? raw) (name raw)
                  (string? raw) (str/trim raw)
                  :else nil)]
    (when-not (str/blank? s)
      (let [base (-> s
                     str/lower-case
                     (str/split #"[-_]" 2)
                     first
                     keyword)]
        (when (supported-locale? base)
          base)))))

(defn- parse-lang-entry
  [entry]
  (let [[tag & params] (map str/trim (str/split entry #";"))
        q (or (some (fn [p]
                      (when (str/starts-with? (str/lower-case p) "q=")
                        (try
                          (Double/parseDouble (subs p 2))
                          (catch NumberFormatException _ 0.0))))
                    params)
              1.0)]
    {:locale (normalize-locale tag)
     :q q}))

(defn parse-accept-language
  [header]
  (when (and (string? header) (not (str/blank? header)))
    (->> (str/split header #",")
         (map parse-lang-entry)
         (filter #(and (:locale %) (pos? (:q %))))
         (sort-by (comp - :q))
         first
         :locale)))

(defn resolve-locale
  [{:keys [user-locale cookie-locale accept-language]}]
  (or (normalize-locale user-locale)
      (normalize-locale cookie-locale)
      (parse-accept-language accept-language)
      default-locale))

(def dictionaries
  {:en en/translations
   :es es/translations
   :et et/translations
   :tongue/fallback default-locale})

(defn build-translator
  ([] (build-translator dictionaries))
  ([dicts]
   (tongue/build-translate dicts)))

(def ^:private fallback-translator
  (delay (build-translator)))

(defn translate
  [translator locale key & args]
  (let [tr (or translator @fallback-translator)
        loc (or (normalize-locale locale) default-locale)]
    (apply tr loc key args)))

(defn translator-fn
  ([{:keys [translator locale]}]
   (translator-fn translator locale))
  ([translator locale]
   (let [loc (or (normalize-locale locale) default-locale)]
     (fn [key & args]
       (apply translate translator loc key args)))))

(defn translate-error
  [translator locale err]
  (cond
    (keyword? err) (translate translator locale err)
    (and (map? err) (:code err)) (apply translate translator locale (:code err) (:args err))
    (string? err) err
    :else (str err)))

(defn format-date
  [translator locale inst]
  (when inst
    (translate translator locale :fmt/date inst)))

(defn format-date-time
  [translator locale inst]
  (when inst
    (translate translator locale :fmt/date-time inst)))

(defn format-number
  [translator locale n]
  (when (some? n)
    (translate translator locale :fmt/number n)))
