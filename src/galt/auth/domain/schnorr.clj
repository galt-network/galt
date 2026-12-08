(ns galt.auth.domain.schnorr
  (:import
   [java.math BigInteger]
   [java.security MessageDigest]
   [java.util Arrays]
   [org.bouncycastle.asn1.sec SECNamedCurves]
   [org.bouncycastle.util BigIntegers]))

(def ^:private secp256k1 (SECNamedCurves/getByName "secp256k1"))
(def ^:private generator (.getG secp256k1))
(def ^:private order (.getN secp256k1))
(def ^:private field-prime (BigInteger. "fffffffffffffffffffffffffffffffffffffffffffffffffffffffefffffc2f" 16))
(def ^:private challenge-tag (.digest (MessageDigest/getInstance "SHA-256") (.getBytes "BIP0340/challenge")))

(defn- bytes->int [bytes] (BigInteger. 1 ^bytes bytes))

(defn- int->32-bytes [^BigInteger value]
  (BigIntegers/asUnsignedByteArray 32 value))

(defn- challenge [r-bytes pubkey message]
  (.mod (bytes->int (.digest (MessageDigest/getInstance "SHA-256")
                             (byte-array (concat challenge-tag challenge-tag r-bytes pubkey message))))
        order))

(defn- lift-x [pubkey]
  (try (.decodePoint (.getCurve secp256k1) (byte-array (concat [(byte 2)] pubkey)))
       (catch IllegalArgumentException _ nil)))

(defn verify
  "BIP-340: true when `signature` (64 bytes) is a valid signature of `message` (32 bytes) by the x-only `pubkey` (32 bytes)."
  ^Boolean [^bytes pubkey ^bytes message ^bytes signature]
  (boolean
   (try
     (let [r (bytes->int (Arrays/copyOfRange signature 0 32))
           s (bytes->int (Arrays/copyOfRange signature 32 64))]
       (when-let [point (and (= 32 (alength pubkey))
                             (= 32 (alength message))
                             (neg? (.compareTo r field-prime))
                             (neg? (.compareTo s order))
                             (lift-x pubkey))]
         (let [commitment (.subtract (.multiply generator s)
                                     (.multiply point (challenge (int->32-bytes r) pubkey message)))]
           (when (not (.isInfinity commitment))
             (let [encoded (.getEncoded (.normalize commitment) false)]
               (and (zero? (bit-and 1 (aget encoded 64)))
                    (Arrays/equals (Arrays/copyOfRange signature 0 32) (Arrays/copyOfRange encoded 1 33))))))))
     (catch RuntimeException _ false))))
