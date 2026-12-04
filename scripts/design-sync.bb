#!/usr/bin/env bb

(require '[cheshire.core :as json]
         '[clojure.string :as str])

(defn fail [message]
  (binding [*out* *err*]
    (println message))
  (System/exit 1))

(defn object-end [source start]
  (loop [i start depth 0 in-string false escaped false]
    (when (>= i (count source))
      (fail "Tailwind config object is not terminated"))
    (let [c (.charAt source i)]
      (cond
        escaped (recur (inc i) depth in-string false)
        (and in-string (= c \\)) (recur (inc i) depth true true)
        (= c \") (recur (inc i) depth (not in-string) false)
        in-string (recur (inc i) depth true false)
        (or (= c \{) (= c \[)) (recur (inc i) (inc depth) false false)
        (or (= c \}) (= c \]))
        (if (= depth 1)
          (inc i)
          (recur (inc i) (dec depth) false false))
        :else (recur (inc i) depth false false)))))

(defn quote-keys [source]
  (let [out (StringBuilder.)
        length (count source)]
    (loop [i 0 in-string false escaped false]
      (if (>= i length)
        (str out)
        (let [c (.charAt source i)]
          (cond
            escaped (do (.append out c) (recur (inc i) in-string false))
            (and in-string (= c \\)) (do (.append out c) (recur (inc i) true true))
            (= c \") (do (.append out c) (recur (inc i) (not in-string) false))
            in-string (do (.append out c) (recur (inc i) true false))
            (or (Character/isLetter c) (= c \_) (= c \$))
            (let [identifier (re-find #"^[A-Za-z_$][A-Za-z0-9_$-]*" (subs source i))
                  end (+ i (count identifier))]
              (if (str/starts-with? (str/triml (subs source end)) ":")
                (.append out (str "\"" identifier "\""))
                (.append out identifier))
              (recur end false false))
            :else (do (.append out c) (recur (inc i) false false))))))))

(defn config [html]
  (let [marker (str/index-of html "tailwind.config")
        _ (when-not marker (fail "No tailwind.config block found in the exported screen"))
        start (str/index-of html "{" marker)
        _ (when-not start (fail "No Tailwind config object found after tailwind.config"))]
    (-> html
        (subs start (object-end html start))
        quote-keys
        json/parse-string)))

(def font-fallbacks
  {"Plus Jakarta Sans" "sans-serif"
   "Playfair Display" "serif"
   "JetBrains Mono" "monospace"})

(def generic-families
  #{"serif" "sans-serif" "monospace" "cursive" "fantasy" "system-ui" "ui-serif" "ui-sans-serif" "ui-monospace"})

(defn font-stack [families]
  (let [families (if (string? families) [families] families)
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
    (emit-colors (get theme "colors"))
    (emit-radii (get theme "borderRadius"))
    (emit-spacing (get theme "spacing"))
    (emit-fonts (get theme "fontFamily"))
    (emit-text (get theme "fontSize"))
    (println "}")))

(apply -main *command-line-args*)
