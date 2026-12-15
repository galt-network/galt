(ns galt.learn.adapters.package-source-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [galt.learn.adapters.package-source :as package-source]
            [galt.learn.domain.use-cases.import-package :as import-package])
  (:import (java.io ByteArrayOutputStream)
           (java.util.zip ZipEntry ZipOutputStream)))

(defn- ->bytes
  [content]
  (.getBytes (str content) "UTF-8"))

(defn- zip-bytes
  [entries]
  (let [out (ByteArrayOutputStream.)]
    (with-open [zip (ZipOutputStream. out)]
      (doseq [[path content] entries]
        (.putNextEntry zip (ZipEntry. path))
        (.write zip (if (bytes? content) content (->bytes content)))
        (.closeEntry zip)))
    (.toByteArray out)))

(defn- uploaded-zip
  [entries]
  {:filename "package.zip"
   :content-type "application/zip"
   :bytes (zip-bytes entries)})

(defn- text
  [package path]
  (some-> (get-in package [:files path :bytes]) (String. "UTF-8")))

(defn- u16
  [^bytes b i]
  (bit-or (bit-and (int (aget b i)) 0xff)
          (bit-shift-left (bit-and (int (aget b (inc i))) 0xff) 8)))

(defn- u32
  [^bytes b i]
  (long (bit-or (long (u16 b i))
                (bit-shift-left (long (u16 b (+ i 2))) 16))))

(defn- set-u16!
  [^bytes b i v]
  (aset-byte b i (unchecked-byte (bit-and v 0xff)))
  (aset-byte b (inc i) (unchecked-byte (bit-and (bit-shift-right v 8) 0xff))))

(defn- set-u32!
  [^bytes b i v]
  (dotimes [n 4]
    (aset-byte b (+ i n) (unchecked-byte (bit-and (bit-shift-right (long v) (* n 8)) 0xff)))))

(defn- central-entry-offset
  [^bytes bs entry-name]
  (let [name-bytes (->bytes entry-name)
        name-len (alength name-bytes)]
    (loop [i 0]
      (when (<= (+ i 46 name-len) (alength bs))
        (if (and (= 0x02014b50 (u32 bs i))
                 (= entry-name (String. bs (int (+ i 46)) (int name-len) "UTF-8")))
          i
          (recur (inc i)))))))

(defn- patch-central-entry
  [entries entry-name patch]
  (let [bs (aclone ^bytes (zip-bytes entries))
        pos (central-entry-offset bs entry-name)]
    (when (nil? pos)
      (throw (ex-info "central entry not found" {:entry entry-name})))
    (patch bs pos)
    bs))

(defn- replace-all-bytes
  [^bytes bs from to]
  (let [from-bytes (->bytes from)
        to-bytes (->bytes to)
        n (alength from-bytes)
        out (aclone bs)]
    (loop [i 0]
      (when (<= (+ i n) (alength bs))
        (if (every? zero? (map #(bit-and (bit-xor (aget bs (+ i %))
                                                   (aget from-bytes %)) 0xff)
                               (range n)))
          (do (dotimes [j n]
                (aset-byte out (+ i j) (aget to-bytes j)))
              (recur (+ i n)))
          (recur (inc i)))))
    out))

(deftest reads-a-zip-with-one-top-level-package-folder
  (let [package (package-source/read-zip-package
                 (uploaded-zip {"sound-money/README.md" "readme"
                                "sound-money/assets/thumb.png" "png-bytes"}))]
    (is (empty? (:errors package)))
    (is (= "sound-money" (:name package)))
    (is (= #{"README.md" "assets/thumb.png"} (set (keys (:files package)))))
    (is (= "readme" (text package "README.md")))
    (is (= "png-bytes" (text package "assets/thumb.png")))
    (is (= 9 (get-in package [:files "assets/thumb.png" :size])))))

(deftest zip-must-have-one-top-level-package-folder
  (doseq [[label entries]
          [["root README" {"README.md" "readme"
                           "sound-money/assets/thumb.png" "png"}]
           ["multiple roots" {"sound-money/README.md" "readme"
                              "other/README.md" "readme"}]
           ["root file" {"README.md" "readme"}]]]
    (testing label
      (let [result (package-source/read-zip-package (uploaded-zip entries))
            errors (str/join "\n" (:errors result))]
        (is (seq (:errors result)))
        (is (str/includes? errors "zip the package folder"))
        (is (empty? (:files result)))))))

(deftest zip-entry-attacks-are-rejected
  (doseq [[label entries expected]
          [["absolute path" {"/etc/passwd" "x"} "absolute path"]
           ["traversal" {"sound-money/../evil.txt" "x"} "escapes"]
           ["backslash traversal" {"sound-money\\..\\evil.txt" "x"} "escapes"]]]
    (testing label
      (let [result (package-source/read-zip-package (uploaded-zip entries))]
        (is (str/includes? (str/join "\n" (:errors result)) expected))
        (is (empty? (:files result))))))
  (testing "symlink"
    (let [entries {"sound-money/README.md" "readme"
                   "sound-money/link" "target"}
          bs (patch-central-entry
              entries "sound-money/link"
              (fn [^bytes bs pos]
                (set-u16! bs (+ pos 4) 0x0314)
                (set-u32! bs (+ pos 38) (bit-shift-left 0xa000 16))))
          result (package-source/read-zip-package {:bytes bs})]
      (is (str/includes? (str/join "\n" (:errors result)) "symbolic link"))
      (is (empty? (:files result)))))
  (testing "duplicate entry"
    (let [bs (replace-all-bytes
              ^bytes (zip-bytes {"sound-money/a.txt" "a"
                                 "sound-money/b.txt" "b"})
              "sound-money/b.txt" "sound-money/a.txt")
          result (package-source/read-zip-package {:bytes bs})]
      (is (str/includes? (str/join "\n" (:errors result)) "duplicate"))
      (is (empty? (:files result)))))
  (testing "not a zip"
    (let [result (package-source/read-zip-package {:bytes (->bytes "not a zip")})]
      (is (str/includes? (str/join "\n" (:errors result)) "not a valid ZIP")))))

(deftest zip-declared-size-and-file-count-limits
  (testing "declared uncompressed size over cap"
    (let [bs (patch-central-entry
              {"sound-money/README.md" "x"}
              "sound-money/README.md"
              (fn [^bytes bs pos]
                (set-u32! bs (+ pos 24) (inc import-package/max-package-bytes))))
          result (package-source/read-zip-package {:bytes bs})]
      (is (str/includes? (str/join "\n" (:errors result)) "150 MB"))
      (is (empty? (:files result)))))
  (testing "file count over cap"
    (let [entries (into {"sound-money/README.md" "x"}
                        (map (fn [i] [(str "sound-money/file-" i ".txt") "x"]))
                        (range import-package/max-package-files))
          result (package-source/read-zip-package (uploaded-zip entries))]
      (is (str/includes? (str/join "\n" (:errors result)) "200"))
      (is (empty? (:files result)))))
  (testing "extraction stops when actual bytes cross cap"
    (let [bs (patch-central-entry
              {"sound-money/README.md" "0123456789abcdef"}
              "sound-money/README.md"
              (fn [^bytes bs pos]
                (set-u32! bs (+ pos 24) 0)))]
      (with-redefs [import-package/max-package-bytes 10]
        (let [result (package-source/read-zip-package {:bytes bs})]
          (is (str/includes? (str/join "\n" (:errors result)) "when extracted"))
          (is (empty? (:files result))))))))

(deftest invalid-zip-argument-is-rejected
  (is (str/includes? (str/join "\n" (:errors (package-source/read-zip-package nil)))
                     "Choose a .zip")))
