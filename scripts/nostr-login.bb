#!/usr/bin/env bb
;; nostr-login.bb - stand-in Nostr signer for logging into GALT during development.
;;
;; The GALT browser login signs a server challenge with a Nostr key (NIP-42
;; style event, kind 22242). This script acts like that signer: it derives the
;; dev user's Nostr key, reads the challenge from the Datastar SSE endpoint,
;; signs the event with a pure babashka BIP-340 Schnorr signature and POSTs it
;; back. It never touches GALT internals - only its HTTP endpoints.
;;
;; Usage:
;;   bb scripts/nostr-login.bb <user> [--base-url URL] [--purpose login|link] [--return-to PATH]
;;   bb scripts/nostr-login.bb --pubkey <user>
;;   bb scripts/nostr-login.bb --list
;;   bb scripts/nostr-login.bb --self-test
;;
;; Options:
;;   --base-url URL    GALT root URL (default: http://localhost:8081)
;;   --purpose P       challenge purpose: login (default) or link
;;   --return-to PATH  path to land on after login
;;   --config PATH     EDN config (default: scripts/lnurl-login.edn)
;;   --wordlist PATH   BIP39 wordlist (default: scripts/bip39-english.txt)
;;
;; Keys are NIP-06 keys: m/44'/1237'/0'/0/0 from the same seeds as
;; scripts/lnurl-login.edn, so a script user keeps one identity across runs.

(ns nostr-login
  (:require
   [babashka.fs :as fs]
   [babashka.http-client :as http]
   [cheshire.core :as json]
   [clojure.edn :as edn]
   [clojure.java.io :as io]
   [clojure.string :as str])
  (:import
   [java.math BigInteger]
   [java.net URI]
   [java.nio.charset StandardCharsets]
   [java.security MessageDigest SecureRandom]
   [java.text Normalizer Normalizer$Form]
   [javax.crypto Mac]
   [javax.crypto.spec SecretKeySpec]))

;;; ---------------------------------------------------------------------------
;;; byte / hex helpers
;;; ---------------------------------------------------------------------------

(defn bytes->hex [^bytes ba]
  (let [sb (StringBuilder.)]
    (dotimes [i (alength ba)]
      (.append sb (format "%02x" (bit-and (aget ba i) 0xff))))
    (.toString sb)))

(defn hex->bytes [s]
  (let [s (str/replace (str s) #"\s" "")
        s (if (odd? (count s)) (str "0" s) s)]
    (byte-array (map (fn [i]
                       (unchecked-byte (Integer/parseInt (subs s (* 2 i) (+ 2 (* 2 i))) 16)))
                     (range (quot (count s) 2))))))

(defn concat-bytes [& arrs]
  (byte-array (mapcat seq arrs)))

(defn subarray [^bytes ba from to]
  (let [n (- to from) out (byte-array n)]
    (System/arraycopy ba from out 0 n)
    out))

(defn barray [& xs] (byte-array (map unchecked-byte xs)))

(defn utf8 ^bytes [s] (.getBytes ^String s StandardCharsets/UTF_8))

(defn bigint->bytes
  "Unsigned big-endian bytes of x, left-padded/truncated to len."
  [x ^long len]
  (let [x (biginteger x)
        raw (.toByteArray ^BigInteger x)
        raw (if (and (> (alength raw) 1) (zero? (aget raw 0)))
              (subarray raw 1 (alength raw))
              raw)]
    (cond
      (> (alength raw) len) (subarray raw (- (alength raw) len) (alength raw))
      (< (alength raw) len) (concat-bytes (byte-array (- len (alength raw))) raw)
      :else raw)))

(defn bytes->bigint [^bytes ba] (BigInteger. 1 ba))

(defn bytes-xor [^bytes a ^bytes b]
  (byte-array (map (fn [x y]
                     (unchecked-byte (bit-xor (bit-and x 0xff) (bit-and y 0xff))))
                   a b)))

;;; ---------------------------------------------------------------------------
;;; hashing
;;; ---------------------------------------------------------------------------

(defn sha256 [^bytes ba] (.digest (MessageDigest/getInstance "SHA-256") ba))

(defn hmac [algo ^bytes key ^bytes msg]
  (let [m (Mac/getInstance algo)]
    (.init m (SecretKeySpec. key algo))
    (.doFinal m msg)))

(defn hmac-sha256 [k m] (hmac "HmacSHA256" k m))
(defn hmac-sha512 [k m] (hmac "HmacSHA512" k m))

(defn pbkdf2-sha512
  "PBKDF2-HMAC-SHA512 (babashka has no java.security.spec.PBEKeySpec)."
  [^bytes password ^bytes salt ^long iterations ^long dk-len]
  (let [h-len 64
        blocks (long (Math/ceil (/ (double dk-len) h-len)))
        out (java.io.ByteArrayOutputStream.)]
    (dotimes [i blocks]
      (let [i-bytes (bigint->bytes (BigInteger/valueOf (inc i)) 4)
            u1 (hmac-sha512 password (concat-bytes salt i-bytes))
            t (byte-array u1)]
        (loop [j 1 u u1]
          (when (< j iterations)
            (let [u2 (hmac-sha512 password u)]
              (dotimes [b (alength t)]
                (aset t b (unchecked-byte (bit-xor (aget t b) (aget u2 b)))))
              (recur (inc j) u2))))
        (.write out t 0 (alength t))))
    (subarray (.toByteArray out) 0 dk-len)))

(defn random-bytes [^long n]
  (let [b (byte-array n)]
    (.nextBytes (SecureRandom.) b)
    b))

;;; ---------------------------------------------------------------------------
;;; secp256k1
;;; ---------------------------------------------------------------------------

(def ^BigInteger p (BigInteger. "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEFFFFFC2F" 16))
(def ^BigInteger n (BigInteger. "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEBAAEDCE6AF48A03BBFD25E8CD0364141" 16))
(def ^BigInteger gx (BigInteger. "79BE667EF9DCBBAC55A06295CE870B07029BFCDB2DCE28D959F2815B16F81798" 16))
(def ^BigInteger gy (BigInteger. "483ADA7726A3C4655DA4FBFC0E1108A8FD17B448A68554199C47D08FFB10D4B8" 16))
(def G [gx gy])

(defn mod-p ^BigInteger [x] (.mod (biginteger x) p))
(defn mod-n ^BigInteger [x] (.mod (biginteger x) n))

(defn b+ ^BigInteger [a b] (.add ^BigInteger (biginteger a) ^BigInteger (biginteger b)))
(defn b- ^BigInteger [a b] (.subtract ^BigInteger (biginteger a) ^BigInteger (biginteger b)))
(defn b* ^BigInteger [a b] (.multiply ^BigInteger (biginteger a) ^BigInteger (biginteger b)))

(defn point-double [P]
  (let [[x y] P]
    (if (nil? x)
      nil
      (let [m (mod-p (b* (mod-p (b* x x)) (BigInteger/valueOf 3)))
            m (mod-p (b* m (.modInverse (mod-p (b* y (BigInteger/valueOf 2))) p)))
            x3 (mod-p (b- (b* m m) (b* x (BigInteger/valueOf 2))))
            y3 (mod-p (b- (b* m (b- x x3)) y))]
        [x3 y3]))))

(defn point-add [P Q]
  (cond
    (nil? P) Q
    (nil? Q) P
    (= P Q) (point-double P)
    (= (first P) (first Q)) nil
    :else (let [[x1 y1] P [x2 y2] Q
                m (mod-p (b* (b- y2 y1) (.modInverse (mod-p (b- x2 x1)) p)))
                x3 (mod-p (b- (b- (b* m m) x1) x2))
                y3 (mod-p (b- (b* m (b- x1 x3)) y1))]
            [x3 y3])))

(defn point-mul [k P]
  (loop [k (mod-n k) acc nil addend P]
    (if (zero? (.signum ^BigInteger k))
      acc
      (recur (.shiftRight ^BigInteger k 1)
             (if (.testBit ^BigInteger k 0) (point-add acc addend) acc)
             (point-double addend)))))

(defn pubkey-compressed-bytes [^BigInteger priv]
  (let [[x y] (point-mul priv G)
        prefix (if (.testBit y 0) (byte 0x03) (byte 0x02))]
    (concat-bytes (byte-array [prefix]) (bigint->bytes x 32))))

;;; ---------------------------------------------------------------------------
;;; BIP-340 Schnorr
;;; ---------------------------------------------------------------------------

(defn even-y? [[_ y]] (not (.testBit ^BigInteger y 0)))

(defn x-only-bytes [[x _]] (bigint->bytes x 32))

(defn tagged-hash
  "BIP-340 tagged hash: SHA256(SHA256(tag) || SHA256(tag) || data)."
  ^bytes [^String tag ^bytes data]
  (let [t (sha256 (utf8 tag))]
    (sha256 (concat-bytes t t data))))

(defn schnorr-sign
  "BIP-340 signature of a 32-byte message with a 32-byte secret key and aux_rand."
  [^bytes sk ^bytes msg ^bytes aux]
  (let [d0 (bytes->bigint sk)]
    (when-not (and (pos? (.signum d0)) (neg? (.compareTo d0 n)))
      (throw (ex-info "invalid Nostr secret key" {})))
    (let [P (point-mul d0 G)
          d (if (even-y? P) d0 (b- n d0))
          t (bytes-xor (bigint->bytes d 32) (tagged-hash "BIP0340/aux" aux))
          rand (tagged-hash "BIP0340/nonce" (concat-bytes t (x-only-bytes P) msg))
          k0 (mod-n (bytes->bigint rand))]
      (when (zero? (.signum k0))
        (throw (ex-info "unlucky zero Schnorr nonce, retry" {})))
      (let [R (point-mul k0 G)
            k (if (even-y? R) k0 (b- n k0))
            e (mod-n (bytes->bigint
                      (tagged-hash "BIP0340/challenge"
                                   (concat-bytes (x-only-bytes R) (x-only-bytes P) msg))))]
        (concat-bytes (x-only-bytes R) (bigint->bytes (mod-n (b+ k (b* e d))) 32))))))

;;; ---------------------------------------------------------------------------
;;; BIP39
;;; ---------------------------------------------------------------------------

(defn load-wordlist [path]
  (let [words (->> (slurp path) str/split-lines (map str/trim) (remove str/blank?) vec)]
    (when-not (= 2048 (count words))
      (throw (ex-info (str "expected 2048 BIP39 words in " path ", got " (count words)) {})))
    words))

(defn normalize-nfkd [s] (Normalizer/normalize ^String s Normalizer$Form/NFKD))

(defn bits-of-byte [b] (for [i (range 7 -1 -1)] (bit-and (bit-shift-right (bit-and b 0xff) i) 1)))

(defn bits->bytes [bits]
  (byte-array (map (fn [chunk] (unchecked-byte (reduce (fn [acc b] (+ (* 2 acc) b)) 0 chunk)))
                   (partition 8 bits))))

(defn entropy->mnemonic
  "BIP39: entropy bytes -> space separated mnemonic using the given wordlist."
  [^bytes entropy words]
  (let [ent-bits (* 8 (alength entropy))
        cs-bits (quot ent-bits 32)
        cs (sha256 entropy)
        bits (take (+ ent-bits cs-bits)
                   (concat (mapcat bits-of-byte entropy)
                           (mapcat bits-of-byte cs)))
        idxs (map #(reduce (fn [acc b] (+ (* 2 acc) b)) 0 %) (partition 11 bits))]
    (str/join " " (map #(nth words %) idxs))))

(defn mnemonic->entropy-bytes
  "Validates a BIP39 mnemonic and returns its entropy bytes."
  [mnemonic words]
  (let [ws (str/split (str/trim mnemonic) #"\s+")]
    (when-not (#{12 15 18 21 24} (count ws))
      (throw (ex-info (str "invalid mnemonic word count: " (count ws)) {})))
    (let [idxs (mapv (fn [w]
                       (let [i (.indexOf ^java.util.List words w)]
                         (when (neg? i) (throw (ex-info (str "unknown BIP39 word: " w) {})))
                         i))
                     ws)
          bits (mapcat (fn [i] (for [b (range 10 -1 -1)] (bit-and (bit-shift-right i b) 1))) idxs)
          total (count bits)
          cs-bits (quot total 33)
          ent-bits (- total cs-bits)
          entropy (bits->bytes (take ent-bits bits))
          expected-cs (take cs-bits (mapcat bits-of-byte (sha256 entropy)))]
      (when-not (= (drop ent-bits bits) expected-cs)
        (throw (ex-info "mnemonic checksum mismatch" {})))
      entropy)))

(defn mnemonic->seed
  "BIP39: mnemonic (+ optional passphrase) -> 64-byte seed."
  [mnemonic passphrase]
  (let [mn (normalize-nfkd (str/join " " (str/split (str/trim mnemonic) #"\s+")))
        salt (normalize-nfkd (str "mnemonic" (or passphrase "")))]
    (pbkdf2-sha512 (utf8 mn) (utf8 salt) 2048 64)))

;;; ---------------------------------------------------------------------------
;;; BIP32 + NIP-06 identity
;;; ---------------------------------------------------------------------------

(def hardened 0x80000000)

(defn bip32-master [^bytes seed]
  (let [i (hmac-sha512 (utf8 "Bitcoin seed") seed)
        key (bytes->bigint (subarray i 0 32))
        chain-code (subarray i 32 64)]
    (when (or (zero? (.signum key)) (>= (.compareTo key n) 0))
      (throw (ex-info "invalid BIP32 master key" {})))
    {:key key :chain-code chain-code}))

(defn bip32-ckd-priv [{:keys [key chain-code]} ^long index]
  (let [data (if (>= index hardened)
               (concat-bytes (barray 0) (bigint->bytes key 32) (bigint->bytes (BigInteger/valueOf index) 4))
               (concat-bytes (pubkey-compressed-bytes key) (bigint->bytes (BigInteger/valueOf index) 4)))
        i (hmac-sha512 chain-code data)
        il (bytes->bigint (subarray i 0 32))
        child (mod-n (b+ il key))]
    (when (zero? (.signum child))
      (throw (ex-info "invalid BIP32 child key" {})))
    {:key child :chain-code (subarray i 32 64)}))

(defn bip32-derive [master path]
  (reduce bip32-ckd-priv master path))

(def nip06-path [(+ hardened 44) (+ hardened 1237) hardened 0 0])

(defn nostr-priv
  "NIP-06 Nostr secret key for a 64-byte BIP39 seed."
  [^bytes seed]
  (:key (bip32-derive (bip32-master seed) nip06-path)))

(defn nostr-pubkey-hex
  "32-byte x-only Nostr public key, hex encoded."
  [^BigInteger priv]
  (bytes->hex (x-only-bytes (point-mul priv G))))

;;; ---------------------------------------------------------------------------
;;; seeds + config
;;; ---------------------------------------------------------------------------

(defn user->seed-bytes
  "Resolve a config user to a 64-byte BIP39 seed.
   :hex-seed is 16/20/24/28/32 bytes of BIP39 entropy; :mnemonic is a phrase."
  [words {:keys [hex-seed mnemonic passphrase]}]
  (cond
    (and hex-seed mnemonic)
    (throw (ex-info "user config must not set both :hex-seed and :mnemonic" {}))

    hex-seed
    (let [entropy (hex->bytes hex-seed)]
      (when-not (#{16 20 24 28 32} (alength entropy))
        (throw (ex-info ":hex-seed must be 16/20/24/28/32 bytes of BIP39 entropy" {})))
      (mnemonic->seed (entropy->mnemonic entropy words) passphrase))

    mnemonic
    (do (mnemonic->entropy-bytes mnemonic words)
        (mnemonic->seed mnemonic passphrase))

    :else
    (throw (ex-info "user config needs either :hex-seed or :mnemonic" {}))))

(defn script-dir []
  (if-let [f *file*]
    (str (fs/parent (fs/absolutize f)))
    "."))

(defn load-config [path]
  (when-not (fs/exists? path)
    (throw (ex-info (str "config file not found: " path) {})))
  (edn/read-string (slurp path)))

(defn config-user [config user]
  (or (get-in config [:users user])
      (throw (ex-info (str "unknown user: " user " (try --list)") {}))))

(defn user->priv [words config user]
  (nostr-priv (user->seed-bytes words (config-user config user))))

;;; ---------------------------------------------------------------------------
;;; cookie jar in a temp file
;;; ---------------------------------------------------------------------------

;; A plain name=value file: java.net.CookieStore cannot be reified in babashka.
(defn read-jar [path]
  (if (fs/exists? path)
    (into {} (keep (fn [line]
                     (let [[nm v] (str/split line #"=" 2)]
                       (when (and (seq nm) v) [nm v])))
                   (str/split-lines (slurp path))))
    {}))

(defn save-jar! [path jar]
  (spit path (str/join "\n" (map (fn [[nm v]] (str nm "=" v)) jar))))

(defn jar-header [jar]
  (str/join "; " (map (fn [[nm v]] (str nm "=" v)) jar)))

(defn absorb-cookies
  "Apply the response's Set-Cookie headers (name=value only; ring-session has no attributes that matter)."
  [jar headers]
  (reduce (fn [j [k vs]]
            (if-not (= "set-cookie" (str/lower-case (name k)))
              j
              (reduce (fn [j sc]
                        (let [[pair] (str/split (str sc) #";" 2)
                              [nm v] (str/split pair #"=" 2)]
                          (if (and nm v) (assoc j (str/trim nm) v) j)))
                      j
                      (if (string? vs) [vs] vs))))
          jar headers))

(def ^:private client (http/client {:follow-redirects :never :connect-timeout 5000}))

(defn request
  "HTTP request that sends and stores the jar's cookies. Redirects are not followed."
  [jar-path method url opts]
  (let [jar (read-jar jar-path)
        headers (cond-> (or (:headers opts) {})
                  (seq jar) (assoc "Cookie" (jar-header jar)))
        resp (http/request (merge {:method method :uri url :client client
                                   :headers headers :throw false}
                                  (dissoc opts :headers)))]
    (save-jar! jar-path (absorb-cookies jar (:headers resp)))
    resp))

(defn get-following
  "GET, following 3xx Location hops by hand so each hop's cookies are kept."
  [jar-path url]
  (loop [url url hops 0]
    (let [resp (request jar-path :get url {})
          location (get-in resp [:headers :location])]
      (if (and location (<= 300 (:status resp) 399) (< hops 5))
        (recur (str (.resolve (URI. url) ^String location)) (inc hops))
        resp))))

;;; ---------------------------------------------------------------------------
;;; server contract
;;; ---------------------------------------------------------------------------

(defn base-url [s] (str/replace (str s) #"/+$" ""))

(defn read-challenge
  "Read the Datastar SSE stream until a challenge signal appears."
  [jar-path base purpose]
  (let [url (str base "/login/nostr/challenge" (when (= "link" purpose) "?purpose=link"))
        resp (request jar-path :get url {:as :stream
                                         :headers {"Datastar-Request" "true"}})
        in (:body resp)
        find-challenge
        (fn []
          (with-open [r (io/reader in)]
            (loop []
              (when-let [line (.readLine r)]
                (let [[_ payload] (re-find #"^data:\s*(.*)$" line)
                      payload (some-> payload (str/replace #"^signals\s*" ""))
                      parsed (when payload
                               (try (json/parse-string payload true)
                                    (catch Exception _ nil)))]
                  (if-let [ch (:challenge parsed)]
                    ch
                    (recur)))))))
        ch (deref (future (try (find-challenge) (catch Exception _ nil))) 10000 nil)]
    (try (.close ^java.io.InputStream in) (catch Exception _ nil))
    (when-not ch
      (throw (ex-info (str "no challenge in SSE response from " url) {})))
    ch))

(defn auth-event
  "NIP-42 style kind 22242 event id and BIP-340 signature."
  [^BigInteger priv pub-hex base challenge]
  (let [created-at (quot (System/currentTimeMillis) 1000)
        tags [["relay" base]]
        serialized (json/generate-string [0 pub-hex created-at 22242 tags challenge])
        id (bytes->hex (sha256 (utf8 serialized)))
        sig (bytes->hex (schnorr-sign (bigint->bytes priv 32)
                                     (hex->bytes id)
                                     (random-bytes 32)))]
    {"pubkey" pub-hex
     "created_at" created-at
     "kind" 22242
     "tags" tags
     "content" challenge
     "id" id
     "sig" sig}))

(defn with-return-to [url return-to]
  (if (str/blank? return-to)
    url
    (str url (if (str/includes? url "?") "&" "?")
         "return_to=" (java.net.URLEncoder/encode ^String return-to "UTF-8"))))

(defn absolute-url [base url]
  (if (re-find #"^https?://" url) url (str base url)))

(defn do-login [opts user config words]
  (let [priv (user->priv words config user)
        pub-hex (nostr-pubkey-hex priv)
        base (base-url (:base-url opts))
        jar (str (fs/create-temp-file {:prefix "galt-nostr-login-" :suffix ".cookies"}))
        attempt (fn []
                  (request jar :get (str base "/login") {})
                  (let [challenge (read-challenge jar base (:purpose opts))
                        event (auth-event priv pub-hex base challenge)
                        resp (request jar :post (str base "/login/nostr/verify")
                                      {:headers {"Content-Type" "application/json"}
                                       :body (json/generate-string {"event" event})})
                        parsed (try (json/parse-string (str (:body resp)) true)
                                    (catch Exception _ nil))]
                    (if (and (= 200 (:status resp)) (= "OK" (:status parsed)))
                      parsed
                      (throw (ex-info
                              (str "nostr verify failed (HTTP " (:status resp) "): "
                                   (or (:reason parsed) (str/trim (str (:body resp)))))
                              {:status (:status resp)})))))]
    (try
      (when (:verbose opts)
        (println (str "nostr pubkey:   " pub-hex))
        (println (str "cookie jar:     " jar)))
      (let [parsed (attempt)
            redirect (:redirect parsed)
            resp (get-following jar (with-return-to (absolute-url base redirect) (:return-to opts)))]
        (when (>= (:status resp) 400)
          (throw (ex-info (str "redirect to " redirect " failed (HTTP " (:status resp) ")") {})))
        (println (str "Logged in as " user " (nostr " pub-hex ")")))
      (finally
        (fs/delete-if-exists jar)))))

;;; ---------------------------------------------------------------------------
;;; self-test
;;; ---------------------------------------------------------------------------

;; BIP-340 official test vectors 0-3 (bip-0340/test-vectors.csv), copied here so
;; --self-test works offline.
(def bip340-vectors
  [{:sk "0000000000000000000000000000000000000000000000000000000000000003"
    :pk "F9308A019258C31049344F85F89D5229B531C845836F99B08601F113BCE036F9"
    :aux "0000000000000000000000000000000000000000000000000000000000000000"
    :msg "0000000000000000000000000000000000000000000000000000000000000000"
    :sig "E907831F80848D1069A5371B402410364BDF1C5F8307B0084C55F1CE2DCA821525F66A4A85EA8B71E482A74F382D2CE5EBEEE8FDB2172F477DF4900D310536C0"}
   {:sk "B7E151628AED2A6ABF7158809CF4F3C762E7160F38B4DA56A784D9045190CFEF"
    :pk "DFF1D77F2A671C5F36183726DB2341BE58FEAE1DA2DECED843240F7B502BA659"
    :aux "0000000000000000000000000000000000000000000000000000000000000001"
    :msg "243F6A8885A308D313198A2E03707344A4093822299F31D0082EFA98EC4E6C89"
    :sig "6896BD60EEAE296DB48A229FF71DFE071BDE413E6D43F917DC8DCF8C78DE33418906D11AC976ABCCB20B091292BFF4EA897EFCB639EA871CFA95F6DE339E4B0A"}
   {:sk "C90FDAA22168C234C4C6628B80DC1CD129024E088A67CC74020BBEA63B14E5C9"
    :pk "DD308AFEC5777E13121FA72B9CC1B7CC0139715309B086C960E18FD969774EB8"
    :aux "C87AA53824B4D7AE2EB035A2B5BBBCCC080E76CDC6D1692C4B0B62D798E6D906"
    :msg "7E2D58D8B3BCDF1ABADEC7829054F90DDA9805AAB56C77333024B9D0A508B75C"
    :sig "5831AAEED7B44BB74E5EAB94BA9D4294C49BCF2A60728D8B4C200F50DD313C1BAB745879A5AD954A72C45A91C3A51D3C7ADEA98D82F8481E0E1E03674A6F3FB7"}
   {:sk "0B432B2677937381AEF05BB02A66ECD012773062CF3FA2549E44F58ED2401710"
    :pk "25D1DFF95105F5253C4022F628A996AD3A0D95FBF21D468A1B33F8C160D8F517"
    :aux "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF"
    :msg "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF"
    :sig "7EB0509757E246F19449885651611CB965ECC1A187DD51B64FDA1EDC9637D5EC97582B9CB13DB3933705B32BA982AF5AF25FD78881EBB32771FC5922EFC66EA3"}])

(defn check [label ok?]
  (println (str (if ok? "ok   " "FAIL ") label))
  ok?)

(defn self-test [config words]
  (let [vector-ok
        (doall
         (for [[i {:keys [sk pk aux msg sig]}] (map-indexed vector bip340-vectors)]
           (let [got (bytes->hex (schnorr-sign (hex->bytes sk) (hex->bytes msg) (hex->bytes aux)))]
             (check (str "BIP-340 vector " i) (= (str/lower-case sig) got)))))
        derived (into (sorted-map)
                      (for [u (sort (keys (:users config)))]
                        [u (let [hex (nostr-pubkey-hex (user->priv words config u))]
                             (check (str u " pubkey " hex) (boolean (re-matches #"[0-9a-f]{64}" hex)))
                             hex)]))
        all-hex-ok? (every? #(re-matches #"[0-9a-f]{64}" %) (vals derived))
        distinct? (= 3 (count (set (vals derived))))]
    (check "alice/bob/charlie keys are distinct" distinct?)
    (check "dev keys are 64 hex chars" all-hex-ok?)
    (and (every? true? vector-ok) distinct? all-hex-ok?)))

;;; ---------------------------------------------------------------------------
;;; CLI
;;; ---------------------------------------------------------------------------

(def usage
  (str/join
   \newline
   ["Usage:"
    "  bb scripts/nostr-login.bb <script-username> [--base-url http://localhost:8081] [--purpose login|link] [--return-to /path]"
    "  bb scripts/nostr-login.bb --pubkey <script-username>"
    "  bb scripts/nostr-login.bb --list"
    "  bb scripts/nostr-login.bb --self-test"
    ""
    "Options:"
    "  --base-url URL    GALT root URL (default: http://localhost:8081)"
    "  --purpose P       challenge purpose: login (default) or link"
    "  --return-to PATH  path to land on after login"
    "  --config PATH     EDN config (default: scripts/lnurl-login.edn)"
    "  --wordlist PATH   BIP39 wordlist (default: scripts/bip39-english.txt)"
    "  --verbose         print the pubkey and cookie jar path"]))

(defn parse-args [args]
  (loop [args args
         opts {:config nil :wordlist nil :base-url "http://localhost:8081"
               :purpose "login" :return-to nil :pubkey nil :list false
               :self-test false :verbose false}
         positional []]
    (if (empty? args)
      [opts positional]
      (let [a (first args)]
        (case a
          "--config" (recur (rest (rest args)) (assoc opts :config (second args)) positional)
          "--wordlist" (recur (rest (rest args)) (assoc opts :wordlist (second args)) positional)
          "--base-url" (recur (rest (rest args)) (assoc opts :base-url (second args)) positional)
          "--purpose" (recur (rest (rest args)) (assoc opts :purpose (second args)) positional)
          "--return-to" (recur (rest (rest args)) (assoc opts :return-to (second args)) positional)
          "--pubkey" (recur (rest (rest args)) (assoc opts :pubkey (second args)) positional)
          "--list" (recur (rest args) (assoc opts :list true) positional)
          "--self-test" (recur (rest args) (assoc opts :self-test true) positional)
          "--verbose" (recur (rest args) (assoc opts :verbose true) positional)
          "--help" (do (println usage) (System/exit 0))
          "-h" (do (println usage) (System/exit 0))
          (recur (rest args) opts (conj positional a)))))))

(defn -main [& args]
  (let [[opts positional] (parse-args args)
        dir (script-dir)
        config-path (or (:config opts) (str dir "/lnurl-login.edn"))
        wordlist-path (or (:wordlist opts) (System/getenv "BIP39_WORDLIST") (str dir "/bip39-english.txt"))]
    (cond
      (:self-test opts)
      (let [ok? (self-test (load-config config-path) (load-wordlist wordlist-path))]
        (when-not ok? (System/exit 1)))

      (:pubkey opts)
      (println (nostr-pubkey-hex (user->priv (load-wordlist wordlist-path)
                                             (load-config config-path)
                                             (:pubkey opts))))

      (:list opts)
      (let [config (load-config config-path)]
        (if (seq (:users config))
          (doseq [[k v] (sort-by key (:users config))]
            (println (str k "\t" (cond (:mnemonic v) "(mnemonic)"
                                       (:hex-seed v) "(hex-seed)"
                                       :else "(no seed)"))))
          (println "no users configured")))

      (= 1 (count positional))
      (do-login opts (first positional) (load-config config-path) (load-wordlist wordlist-path))

      :else
      (do (println usage) (System/exit 1)))))

(defn error-text [e]
  (let [causes (take-while some? (iterate #(.getCause ^Throwable %) e))
        msgs (remove str/blank? (map #(.getMessage ^Throwable %) causes))]
    (or (first msgs)
        (str/join " <- " (distinct (map #(.getSimpleName ^Class (class %)) causes))))))

(when (= *file* (System/getProperty "babashka.file"))
  (try
    (apply -main *command-line-args*)
    (catch Exception e
      (binding [*out* *err*]
        (println (str "Error: " (error-text e))))
      (System/exit 1))))
