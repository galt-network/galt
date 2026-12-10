(ns galt.core.no-ip-location-lookup-test
  (:require
   [clojure.java.io :as io]
   [clojure.string :as str]
   [clojure.test :refer [deftest is]]))

(def ^:private needle
  (re-pattern (str "(?i)" "geo" "ip")))

(def ^:private roots
  [".dockerignore"
   ".github"
   ".gitignore"
   "AGENTS.md"
   "DESIGN.md"
   "Dockerfile"
   "GLOSSARY.md"
   "LLM_CODE_STYLE.md"
   "README.md"
   "build.clj"
   "config"
   "deps.edn"
   "dev"
   "docker-entrypoint.sh"
   "docs"
   "resources"
   "scripts"
   "src"
   "test"])

(defn- files
  [root]
  (let [file (io/file root)]
    (cond
      (.isDirectory file)
      (->> (file-seq file)
           (filter #(.isFile ^java.io.File %))
           (remove #(str/includes? (.getPath ^java.io.File %) "resources/uploads")))

      (.isFile file) [file]
      :else [])))

(deftest no-ip-location-lookup-references-remain
  (let [offenders (->> roots
                       (mapcat files)
                       (filter #(re-find needle (slurp %)))
                       (map #(.getPath ^java.io.File %))
                       sort)]
    (is (empty? offenders)
        (str "IP location lookup references remain: " (str/join ", " offenders)))))
