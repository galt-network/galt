(ns galt.core.design-tokens-test
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]))

(def ^:private theme-source (slurp "resources/css/tailwind.css"))

(defn- block
  [source start]
  (subs source (str/index-of source start)
        (str/index-of source "\n}" (str/index-of source start))))

(def ^:private dark-theme (block theme-source "@theme static {"))
(def ^:private light-theme (block theme-source "html.light {"))

(defn- token-value
  [source token]
  (second (re-find (re-pattern (str "(?m)^  " (java.util.regex.Pattern/quote token) ": ([^;]+);")) source)))

(def ^:private removed-roles
  ["primary-hover"
   "on-primary-fixed-variant"
   "inverse-primary"
   "on-secondary-container"
   "secondary-fixed-dim"
   "on-secondary-fixed"
   "on-secondary-fixed-variant"
   "tertiary"
   "on-tertiary"
   "tertiary-container"
   "on-tertiary-container"
   "tertiary-fixed"
   "tertiary-fixed-dim"
   "on-tertiary-fixed"
   "on-tertiary-fixed-variant"
   "neutral"
   "surface-tint"
   "inverse-surface"
   "inverse-on-surface"
   "outline-variant"
   "error"
   "on-error"
   "error-container"
   "on-error-container"
   "success"])

(deftest font-stacks-fall-back-to-generic-families
  (let [stacks (re-seq #"(?m)^  --font-[a-z-]+: ([^;]+);" theme-source)]
    (is (= 10 (count stacks)))
    (doseq [[_ stack] stacks]
      (is (str/includes? stack ", "))
      (is (re-find #", (sans-serif|serif|monospace)$" stack)))))

(deftest radii-are-the-screen-values
  (is (str/includes? theme-source "  --radius: 0.125rem;"))
  (is (str/includes? theme-source "  --radius-lg: 0.25rem;"))
  (is (str/includes? theme-source "  --radius-xl: 0.5rem;")))

(deftest typography-matches-stitch-2-1-0
  (testing "headline-md is 24px/32px and headline-sm is 20px/28px"
    (is (= "24px" (token-value dark-theme "--text-headline-md")))
    (is (= "32px" (token-value dark-theme "--text-headline-md--line-height")))
    (is (= "20px" (token-value dark-theme "--text-headline-sm")))
    (is (= "28px" (token-value dark-theme "--text-headline-sm--line-height")))))

(deftest dark-colors-match-stitch-2-1-0
  (is (= "#e5e1e4" (token-value dark-theme "--color-on-background")))
  (is (= "#251a00" (token-value dark-theme "--color-on-primary-fixed")))
  (is (= "#412d00" (token-value dark-theme "--color-on-secondary"))))

(deftest light-overrides-match-stitch-2-1-0
  (is (= "#44444a" (token-value light-theme "--color-on-surface-variant")))
  (is (= "#1a1a1e" (token-value light-theme "--color-on-background")))
  (is (= "#eeeeea" (token-value light-theme "--color-surface-variant")))
  (is (= "#ffffff" (token-value light-theme "--color-on-primary-fixed")))
  (is (= "#ffffff" (token-value light-theme "--color-on-secondary"))))

(deftest removed-roles-are-absent-from-the-theme
  (doseq [role removed-roles]
    (is (nil? (token-value dark-theme (str "--color-" role)))
        (str "removed role still in the theme: " role))))

(deftest no-source-uses-a-removed-role
  (let [removed (str/join "|" (map java.util.regex.Pattern/quote removed-roles))
        pattern (re-pattern
                  (str "(?:bg|text|border|ring|fill|stroke|outline|from|to|via|shadow|divide|placeholder|caret|accent|decoration)-"
                       "(?:" removed ")(?![a-zA-Z0-9-])"))
        sources (file-seq (io/file "src"))]
    (doseq [file (filter #(.isFile ^java.io.File %) sources)
            :when (re-find #"\.clj[cs]?$" (.getName ^java.io.File file))]
      (is (nil? (re-find pattern (slurp file)))
          (str "removed design role used in " (.getPath ^java.io.File file))))))
