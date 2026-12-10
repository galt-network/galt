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
  (let [stacks (re-seq #"(?m)^  --font-([a-z-]+): ([^;]+);" theme-source)]
    (is (= ["body" "display" "headline" "label"] (map second stacks)))
    (doseq [[_ _ stack] stacks]
      (is (str/includes? stack ", "))
      (is (re-find #", (sans-serif|serif|monospace)$" stack)))))

(deftest radii-are-the-screen-values
  (is (str/includes? theme-source "  --radius: 0.125rem;"))
  (is (str/includes? theme-source "  --radius-lg: 0.25rem;"))
  (is (str/includes? theme-source "  --radius-xl: 0.5rem;")))

(deftest typography-matches-stitch-3-0-0
  (testing "headline-md is 24px/32px and headline-sm is 20px/28px"
    (is (= "24px" (token-value dark-theme "--text-headline-md")))
    (is (= "32px" (token-value dark-theme "--text-headline-md--line-height")))
    (is (= "20px" (token-value dark-theme "--text-headline-sm")))
    (is (= "28px" (token-value dark-theme "--text-headline-sm--line-height"))))
  (testing "label-xs is the v3.0.0 12/16 600 0.06em addition"
    (is (= "12px" (token-value dark-theme "--text-label-xs")))
    (is (= "16px" (token-value dark-theme "--text-label-xs--line-height")))
    (is (= "600" (token-value dark-theme "--text-label-xs--font-weight")))
    (is (= "0.06em" (token-value dark-theme "--text-label-xs--letter-spacing"))))
  (testing "the fading-thumbnail row helpers ship with the theme"
    (is (str/includes? theme-source "@utility img-fade-right"))
    (is (str/includes? theme-source "mask-image: linear-gradient(to right, rgba(0, 0, 0, 1) 28%"))
    (is (str/includes? theme-source "@utility title-clamp-2"))
    (is (str/includes? theme-source "-webkit-line-clamp: 2"))))

(deftest dark-colors-match-stitch-3-0-0
  (is (= "#eef2f7" (token-value dark-theme "--color-on-background")))
  (is (= "#251a00" (token-value dark-theme "--color-on-primary-fixed")))
  (is (= "#002b3d" (token-value dark-theme "--color-on-secondary")))
  (is (= "#38bdf8" (token-value dark-theme "--color-secondary"))))

(deftest light-overrides-match-stitch-3-0-0
  (is (= "#334155" (token-value light-theme "--color-on-surface-variant")))
  (is (= "#0f172a" (token-value light-theme "--color-on-background")))
  (is (= "#e6eef6" (token-value light-theme "--color-surface-variant")))
  (is (= "#ffffff" (token-value light-theme "--color-on-primary-fixed")))
  (is (= "#131313" (token-value light-theme "--color-on-secondary")))
  (is (= "#d97706" (token-value light-theme "--color-primary")))
  (is (= "#2A2A2A" (token-value light-theme "--color-on-primary"))))

(def ^:private v3-roles
  ["accent" "background" "border" "border-gold" "border-subtle" "canvas-base"
   "on-background" "on-primary" "on-primary-container" "on-primary-fixed" "on-secondary"
   "on-surface" "on-surface-variant" "outline" "primary" "primary-container" "primary-fixed"
   "primary-fixed-dim" "secondary" "secondary-container" "secondary-fixed"
   "secondary-fixed-dim" "status-error" "surface" "surface-bright" "surface-container"
   "surface-container-high" "surface-container-highest" "surface-container-low"
   "surface-container-lowest" "surface-dim" "surface-high" "surface-variant" "text-muted"
   "text-primary" "text-secondary"])

(deftest every-v3-role-is-in-the-theme
  (doseq [role v3-roles]
    (is (some? (token-value dark-theme (str "--color-" role)))
        (str "v3.0.0 role missing from the theme: " role))
    (is (not (contains? (set removed-roles) role))
        (str "v3.0.0 role listed as removed: " role))))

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
