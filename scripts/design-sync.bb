#!/usr/bin/env bb

(require '[cheshire.core :as json]
         '[clojure.string :as str])

(defn fail [message]
  (binding [*out* *err*]
    (println message))
  (System/exit 1))

(defn object-end [source start]
  (loop [i start depth 0 quote nil escaped false]
    (when (>= i (count source))
      (fail "Tailwind config object is not terminated"))
    (let [c (.charAt source i)]
      (cond
        escaped (recur (inc i) depth quote false)
        (and quote (= c \\)) (recur (inc i) depth quote true)
        (and quote (= c quote)) (recur (inc i) depth nil false)
        quote (recur (inc i) depth quote false)
        (or (= c \") (= c \')) (recur (inc i) depth c false)
        (or (= c \{) (= c \[)) (recur (inc i) (inc depth) nil false)
        (or (= c \}) (= c \]))
        (if (= depth 1)
          (inc i)
          (recur (inc i) (dec depth) nil false))
        :else (recur (inc i) depth nil false)))))

(defn quote-keys [source]
  (let [out (StringBuilder.)
        length (count source)]
    (loop [i 0 quote nil escaped false]
      (if (>= i length)
        (str out)
        (let [c (.charAt source i)]
          (cond
            escaped (do (.append out c) (recur (inc i) quote false))
            (and quote (= c \\)) (do (.append out c) (recur (inc i) quote true))
            (and quote (= c quote)) (do (.append out \") (recur (inc i) nil false))
            quote (do (.append out (if (and (= quote \') (= c \")) (str "\\" c) c))
                      (recur (inc i) quote false))
            (or (= c \") (= c \')) (do (.append out \") (recur (inc i) c false))
            (or (Character/isLetter c) (= c \_) (= c \$))
            (let [identifier (re-find #"^[A-Za-z_$][A-Za-z0-9_$-]*" (subs source i))
                  end (+ i (count identifier))]
              (if (str/starts-with? (str/triml (subs source end)) ":")
                (.append out (str "\"" identifier "\""))
                (.append out identifier))
              (recur end nil false))
            :else (do (.append out c) (recur (inc i) nil false))))))))

(defn config [html]
  (let [assignment (re-find #"\btailwind\.config\s*=\s*\{" html)
        _ (when-not assignment (fail "No tailwind.config block found in the exported screen"))
        start (dec (+ (str/index-of html assignment) (count assignment)))]
    (-> html
        (subs start (object-end html start))
        quote-keys
        (str/replace #",\s*(?=[}\]])" "")
        json/parse-string)))

(def font-fallbacks
  {"Plus Jakarta Sans" "sans-serif"
   "Playfair Display" "serif"
   "JetBrains Mono" "monospace"})

(def generic-families
  #{"serif" "sans-serif" "monospace" "cursive" "fantasy" "system-ui" "ui-serif" "ui-sans-serif" "ui-monospace"})

(defn font-stack [families]
  (let [families (map #(str/replace % #"^\"|\"$" "")
                      (if (string? families) [families] families))
        fallback (or (some font-fallbacks families) "sans-serif")
        families (if (generic-families (last families))
                   families
                   (conj (vec families) fallback))]
    (str/join ", " (map #(if (re-find #"\s" %) (str "\"" % "\"") %) families))))

(defn sorted-entries [m]
  (sort-by (comp str key) m))

(defn emit-colors [colors]
  (doseq [[name value] (sorted-entries colors)]
    (println (str "  --color-" name ": " value ";"))))

(defn emit-radii [radii]
  (doseq [[name property] [["DEFAULT" "--radius"] ["lg" "--radius-lg"] ["xl" "--radius-xl"]]
          :let [value (get radii name)]
          :when value]
    (println (str "  " property ": " value ";"))))

(defn emit-spacing [spacing]
  (doseq [[name value] (sorted-entries spacing)]
    (println (str "  --spacing-" name ": " value ";"))))

(defn emit-fonts [fonts]
  (doseq [[name families] (sorted-entries fonts)]
    (println (str "  --font-" name ": " (font-stack families) ";"))))

(defn emit-text [sizes]
  (doseq [[name value] (sorted-entries sizes)
          :let [[size options] (if (vector? value) value [value nil])]]
    (println (str "  --text-" name ": " size ";"))
    (doseq [[option property] [["lineHeight" "line-height"]
                               ["letterSpacing" "letter-spacing"]
                               ["fontWeight" "font-weight"]]
            :let [option-value (get options option)]
            :when option-value]
      (println (str "  --text-" name "--" property ": " option-value ";")))))

(defn -main [& args]
  (let [path (first args)
        _ (when-not path (fail "Usage: bb scripts/design-sync.bb <exported-screen.html>"))
        theme (get-in (config (slurp path)) ["theme" "extend"])]
    (when-not theme
      (fail "The exported screen has no theme.extend block"))
    (println "@theme static {")
    (emit-colors (remove #(str/starts-with? (key %) "light-") (get theme "colors")))
    (emit-radii (get theme "borderRadius"))
    (emit-spacing (get theme "spacing"))
    (emit-fonts (get theme "fontFamily"))
    (emit-text (get theme "fontSize"))
    (println "}")))

(apply -main *command-line-args*)
