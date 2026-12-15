(ns galt.learn.domain.package-path
  (:require [clojure.string :as str]))

(defn as-slash
  [raw]
  (str/replace (str raw) "\\" "/"))

(defn absolute?
  [raw]
  (let [path (as-slash raw)]
    (or (str/starts-with? path "/")
        (boolean (re-find #"^[A-Za-z][A-Za-z0-9+.-]*:" path)))))

(defn traversal?
  [raw]
  (some #(= ".." %) (str/split (as-slash raw) #"/")))

(defn clean
  [raw]
  (->> (str/split (as-slash raw) #"/")
       (remove #(or (= % "") (= % ".")))
       (str/join "/")))

(defn normalize-relative
  [raw]
  (cond
    (str/blank? raw)
    {:error :blank}

    (re-find #"^[A-Za-z][A-Za-z0-9+.-]*:" raw)
    {:error :url}

    (str/starts-with? raw "/")
    {:error :absolute}

    (str/includes? raw "\\")
    {:error :backslash}

    :else
    (let [{:keys [segments escape?]}
          (reduce (fn [{:keys [segments escape?] :as acc} seg]
                    (cond
                      (or (= seg "") (= seg ".")) acc
                      (= seg "..") (if (seq segments)
                                     (update acc :segments pop)
                                     (assoc acc :escape? true))
                      :else (update acc :segments conj seg)))
                  {:segments [] :escape? false}
                  (str/split raw #"/"))]
      (cond
        escape? {:error :escape}
        (empty? segments) {:error :empty}
        :else {:path (str/join "/" segments)}))))
