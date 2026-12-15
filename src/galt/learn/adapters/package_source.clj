(ns galt.learn.adapters.package-source
  (:require [clojure.string :as str])
  (:import (java.io File)
           (java.nio.file Files)
           (java.nio.file.attribute FileAttribute)))

(defn- file-bytes
  [{:keys [bytes tempfile content]}]
  (cond
    bytes bytes
    tempfile (Files/readAllBytes (.toPath ^File tempfile))
    (string? content) (.getBytes ^String content "UTF-8")
    :else (byte-array 0)))

(defn- clean-path
  [path]
  (let [path (str/replace path "\\" "/")]
    (if (or (str/blank? path)
            (str/starts-with? path "/")
            (re-find #"^[A-Za-z][A-Za-z0-9+.-]*:" path))
      path
      (->> (str/split path #"/")
           (remove #(or (= % "") (= % ".")))
           (str/join "/")))))

(defn- common-root
  [paths]
  (when (and (seq paths)
             (every? #(str/includes? % "/") paths)
             (not-any? #(str/starts-with? % "/") paths))
    (let [roots (set (map #(first (str/split % #"/")) paths))]
      (when (and (= 1 (count roots))
                 (let [root (first roots)]
                   (not (or (str/blank? root) (= "." root) (= ".." root)))))
        (first roots)))))

(defn read-folder-package
  "Normalize uploaded folder files into the Learn package representation.
  The chosen folder name becomes the package name and its root prefix is
  stripped from file paths."
  [package-name uploaded-files]
  (let [uploaded-files (vec (cond
                              (nil? uploaded-files) []
                              (sequential? uploaded-files) uploaded-files
                              :else [uploaded-files]))
        raw-paths (mapv #(str/replace (str (:filename %)) "\\" "/") uploaded-files)
        root (common-root raw-paths)
        name (or root package-name)
        prefix (when (and name
                          (every? #(str/starts-with? % (str name "/")) raw-paths)
                          (seq raw-paths))
                 (str name "/"))
        files (into {}
                    (map (fn [[file raw-path]]
                           [(clean-path (if (and prefix (str/starts-with? raw-path prefix))
                                          (subs raw-path (count prefix))
                                          raw-path))
                            (let [bs (file-bytes file)]
                              {:bytes bs
                               :size (alength ^bytes bs)
                               :content-type (:content-type file)})]))
                    (map vector uploaded-files raw-paths))]
    {:name name
     :files files}))

(defn folder-file
  "Build an uploaded-file map from a File for folder package readers."
  [^File file content-type]
  {:filename (.getName file)
   :content-type content-type
   :size (.length file)
   :tempfile file})
