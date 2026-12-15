(ns galt.learn.adapters.package-source
  (:require [clojure.string :as str]
            [galt.learn.domain.use-cases.import-package :as import-package])
  (:import (java.io ByteArrayInputStream ByteArrayOutputStream File FileInputStream IOException
                    RandomAccessFile)
           (java.nio.charset StandardCharsets)
           (java.nio.file Files)
           (java.nio.file.attribute FileAttribute)
           (java.util Arrays)
           (java.util.zip ZipInputStream)))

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

(defn- uploaded-zip-source
  [{:keys [tempfile bytes content]}]
  (cond
    tempfile
    (let [^File file tempfile]
      {:length (.length file)
       :read-range (fn [offset length]
                     (with-open [raf (RandomAccessFile. file "r")]
                       (let [buf (byte-array length)]
                         (.seek raf offset)
                         (.readFully raf buf)
                         buf)))
       :input-stream (fn [] (FileInputStream. file))})

    (or bytes (bytes? content) (string? content))
    (let [^bytes bs (cond
                      (bytes? bytes) bytes
                      (bytes? content) content
                      :else (.getBytes ^String content "ISO-8859-1"))]
      {:length (alength bs)
       :read-range (fn [offset length]
                     (Arrays/copyOfRange bs (int offset) (int (+ offset length))))
       :input-stream (fn [] (ByteArrayInputStream. bs))})))

(defn- u16
  [^bytes b i]
  (bit-or (bit-and (int (aget b i)) 0xff)
          (bit-shift-left (bit-and (int (aget b (inc i))) 0xff) 8)))

(defn- u32
  [^bytes b i]
  (long (bit-or (long (u16 b i))
                (bit-shift-left (long (u16 b (+ i 2))) 16))))

(defn- eocd
  [{:keys [length read-range]}]
  (when (>= length 22)
    (let [tail-length (min length (+ 22 65535))
          tail (read-range (- length tail-length) tail-length)]
      (loop [i (- tail-length 22)]
        (when (>= i 0)
          (if (and (= 0x06054b50 (u32 tail i))
                   (= (+ i 22 (u16 tail (+ i 20))) tail-length))
            {:entries (u16 tail (+ i 10))
             :cd-size (u32 tail (+ i 12))
             :cd-offset (u32 tail (+ i 16))}
            (recur (dec i))))))))

(defn- parse-central-entry
  [^bytes cd pos]
  (if (or (> (+ pos 46) (alength cd))
          (not= 0x02014b50 (u32 cd pos)))
    {:error "The uploaded file is not a valid ZIP archive. Choose a .zip file and try again."}
    (let [size (u32 cd (+ pos 24))
          name-length (u16 cd (+ pos 28))
          extra-length (u16 cd (+ pos 30))
          comment-length (u16 cd (+ pos 32))
          attrs (u32 cd (+ pos 38))
          mode (bit-and (unsigned-bit-shift-right attrs 16) 0xffff)
          name-start (+ pos 46)
          next-pos (+ name-start name-length extra-length comment-length)]
      (if (> next-pos (alength cd))
        {:error "The uploaded file is not a valid ZIP archive. Choose a .zip file and try again."}
        (let [name (String. cd (int name-start) (int name-length) StandardCharsets/UTF_8)]
          {:entry {:name name
                   :mode mode
                   :size size
                   :directory? (or (str/ends-with? name "/")
                                   (pos? (bit-and attrs 0x10)))}
           :next next-pos})))))

(defn- central-entries
  [source]
  (if-let [{:keys [entries cd-size cd-offset]} (eocd source)]
    (cond
      (or (= entries 0xffff) (= cd-size 0xffffffff) (= cd-offset 0xffffffff))
      {:error "The ZIP archive uses ZIP64 or has too many entries. Recreate it as a standard .zip file."}

      (> (+ cd-offset cd-size) (:length source))
      {:error "The uploaded file is not a valid ZIP archive. Choose a .zip file and try again."}

      :else
      (let [cd ((:read-range source) cd-offset cd-size)]
        (loop [pos 0 remaining entries acc []]
          (if (zero? remaining)
            {:entries (vec acc)}
            (if (>= pos cd-size)
              {:error "The uploaded file is not a valid ZIP archive. Choose a .zip file and try again."}
              (let [{:keys [entry next error]} (parse-central-entry cd pos)]
                (if error
                  {:error error}
                  (recur next (dec remaining) (conj acc entry)))))))))
    {:error "The uploaded file is not a valid ZIP archive. Choose a .zip file and try again."}))

(defn- normalize-zip-entry
  [raw]
  (let [path (str/replace (str raw) "\\" "/")]
    (cond
      (or (str/starts-with? path "/")
          (boolean (re-find #"^[A-Za-z]:" path)))
      {:kind :absolute :raw raw}

      (some #(= ".." %) (str/split path #"/"))
      {:kind :traversal :raw raw}

      :else
      (let [segments (->> (str/split path #"/")
                          (remove #(or (= % "") (= % "."))))]
        (if (empty? segments)
          {:kind :invalid :raw raw}
          {:path (str/join "/" segments) :raw raw})))))

(defn- entry-path-error
  [{:keys [kind raw]}]
  (case kind
    :absolute (str "ZIP entry \"" raw "\" is an absolute path. Use relative paths inside the package folder and zip it again.")
    :traversal (str "ZIP entry \"" raw "\" escapes the package with \"..\". Remove it and zip the package folder itself again.")
    :invalid (str "ZIP entry \"" raw "\" is not a valid file path. Rename it and zip the package folder itself again.")))

(defn- symlink?
  [{:keys [mode]}]
  (= 0xa000 (bit-and mode 0xf000)))

(defn- inspect-entries
  [entries]
  (reduce (fn [{:keys [seen files] :as acc} entry]
            (let [{:keys [path raw] :as normalized} (normalize-zip-entry (:name entry))]
              (cond
                (symlink? entry)
                (update acc :errors conj
                        (str "ZIP entry \"" (:name entry) "\" is a symbolic link (symlink). Remove the symlink and zip the package folder itself again."))

                (:kind normalized)
                (update acc :errors conj (entry-path-error normalized))

                (contains? seen path)
                (update acc :errors conj
                        (str "ZIP contains duplicate entry \"" raw "\". Remove the duplicate and zip the package folder itself again."))

                :else
                (assoc acc
                       :seen (conj seen path)
                       :files (cond-> files (not (:directory? entry)) (conj (assoc entry :path path)))))))
          {:seen #{} :files [] :errors []}
          entries))

(defn- package-root
  [files]
  (when (and (seq files)
             (every? #(str/includes? (:path %) "/") files))
    (let [roots (set (map #(first (str/split (:path %) #"/")) files))]
      (when (= 1 (count roots))
        (first roots)))))

(defn- structure-errors
  [files]
  (let [paths (map :path files)]
    (cond
      (some #(= "README.md" %) paths)
      ["The ZIP has a README.md at its root. Please zip the package folder itself so the archive contains one top-level folder holding README.md."]

      (some #(not (str/includes? % "/")) paths)
      ["The ZIP has files at its root. Please zip the package folder itself so the archive contains one top-level folder holding README.md."]

      (> (count (set (map #(first (str/split % #"/")) paths))) 1)
      ["The ZIP contains multiple top-level folders. Please zip the package folder itself so the archive contains one top-level folder holding README.md."]

      :else [])))

(defn- limit-label
  [n]
  (if (>= n (* 1024 1024))
    (str (quot n 1048576) " MB")
    (str n " bytes")))

(defn- declared-limit-errors
  [files]
  (let [max-bytes import-package/max-package-bytes
        max-files import-package/max-package-files
        total (reduce + 0 (map :size files))]
    (cond-> []
      (> (count files) max-files)
      (conj (str "The ZIP package has " (count files) " files; keep at most " max-files
                 ". Remove extra files and zip it again."))

      (some #(> (:size %) max-bytes) files)
      (conj (str "A ZIP entry has a declared uncompressed size larger than " (limit-label max-bytes)
                 ". Remove or shrink large files and zip it again."))

      (> total max-bytes)
      (conj (str "The ZIP package has a declared uncompressed size larger than " (limit-label max-bytes)
                 ". Remove or shrink large files and zip it again.")))))

(defn- read-entry-bytes
  [^ZipInputStream zis total max-bytes]
  (let [out (ByteArrayOutputStream.)
        buf (byte-array 65536)]
    (loop [total total]
      (let [n (.read zis buf)]
        (if (neg? n)
          {:bytes (.toByteArray out) :total total}
          (let [total' (+ total n)]
            (if (> total' max-bytes)
              {:exceeded? true}
              (do (.write out buf 0 n)
                  (recur total')))))))))

(defn- extraction-error
  [message]
  {:errors [message] :files {}})

(defn- extract-package
  [source root]
  (let [max-bytes import-package/max-package-bytes
        max-files import-package/max-package-files
        prefix (str root "/")]
    (with-open [zis (ZipInputStream. ^java.io.InputStream ((:input-stream source)))]
      (loop [total 0 file-count 0 files {}]
        (if-let [entry (.getNextEntry zis)]
          (let [{:keys [path] :as normalized} (normalize-zip-entry (.getName entry))]
            (cond
              (.isDirectory entry)
              (recur total file-count files)

              (:kind normalized)
              (extraction-error (entry-path-error normalized))

              (not (str/starts-with? path prefix))
              (extraction-error (str "ZIP entry \"" (.getName entry)
                                     "\" is outside the single top-level package folder. Zip the package folder itself again."))

              (> (inc file-count) max-files)
              (extraction-error (str "The ZIP package has more than " max-files
                                     " files; keep at most " max-files
                                     ". Remove extra files and zip it again."))

              :else
              (let [{:keys [bytes total exceeded?]} (read-entry-bytes zis total max-bytes)]
                (if exceeded?
                  (extraction-error (str "The ZIP package is larger than " (limit-label max-bytes)
                                         " when extracted. Remove or shrink large files and zip it again."))
                  (recur total
                         (inc file-count)
                         (assoc files (subs path (count prefix))
                                {:bytes bytes
                                 :size (alength ^bytes bytes)}))))))
          {:name root
           :files files
           :errors []})))))

(defn read-zip-package
  "Normalize an uploaded ZIP archive into the Learn package representation.
  The single top-level folder becomes the package name and is stripped from
  file paths."
  [uploaded]
  (let [source (when uploaded (uploaded-zip-source uploaded))]
    (if-not source
      {:errors ["Choose a .zip file to import."] :files {}}
      (try
        (let [{:keys [entries error]} (central-entries source)]
          (if error
            {:errors [error] :files {}}
            (let [{:keys [files errors]} (inspect-entries entries)
                  structure (structure-errors files)
                  limits (declared-limit-errors files)
                  all-errors (vec (concat errors structure limits))]
              (if (seq all-errors)
                {:errors all-errors :files {}}
                (if-let [root (package-root files)]
                  (extract-package source root)
                  {:name nil :files {} :errors []})))))
        (catch IOException _
          {:errors ["The uploaded file is not a valid ZIP archive. Choose a .zip file and try again."]
           :files {}})))))
