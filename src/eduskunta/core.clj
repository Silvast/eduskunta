(ns eduskunta.core
  (:require
   [clj-http.client :as client]
   [cheshire.core :as json]
   [clojure.string :as str]
   [clojure.xml :as xml]
   [clojure.java.io :as io]
   [eduskunta.conf :refer [config]])
  (:import [java.io ByteArrayInputStream]))


;; This is a collection of helper functions to fetch data and modify it from the Eduskunta API.

(defn form-url [memo]
  (let [encoded (-> memo
                    (str/replace " " "+")
                    (str/replace "/" "%2F"))]
    (str (:base-url config) encoded)))


(defn fetch-latest-memo
  "Fetches the RSS feed, extracts the first item's title, and calls form-url with it,
   then performs a client/get to the resulting URL."
  []
  (let [rss-response (client/get (:rss-url config))
        rss-body (:body rss-response)
        parsed-xml (xml/parse (ByteArrayInputStream. (.getBytes rss-body "UTF-8")))
        channel (first (filter #(= :channel (:tag %)) (:content parsed-xml)))
        first-item (first (filter #(= :item (:tag %)) (:content channel)))
        title-content (first (filter #(= :title (:tag %)) (:content first-item)))
        title-text (first (:content title-content))
        memo-url (form-url title-text)]
    (client/get memo-url)))

(defn fetch-memo-by-title
  "Fetches a memo by its title. Takes a memo title string and performs a client/get
   to the URL formed by form-url."
  [memo-title]
  (let [memo-url (form-url memo-title)]
    (client/get memo-url)))

(json/decode (:body (fetch-latest-memo)))

(defn extract-xml-data
  "Extract XmlData from the API response.
   Returns a vector of XML strings, one for each row."
  [response]
  (let [body (if (string? (:body response))
               (json/parse-string (:body response) true)
               (:body response))
        row-data (:rowData body)]
    (mapv #(nth % 1) row-data)))

(defn xml-to-json-map
  "Converts an XML element (from clojure.xml/parse) to a JSON-friendly map structure."
  [xml-elem]
  (if (string? xml-elem)
    xml-elem
    (let [tag-name (name (:tag xml-elem))
          attrs (:attrs xml-elem)
          content (:content xml-elem)]
      (cond-> {:tag tag-name}
        (seq attrs) (assoc :attrs attrs)
        (seq content) (assoc :content (mapv xml-to-json-map content))))))

(defn convert-all-xml-to-clj-data
  "Takes a JSON response, extracts all rows' XML data (second element of each row),
   parses each XML, and converts them to JSON-friendly map structures.
   Returns a vector of Clojure maps (one for each row) that can be converted to JSON with json/generate-string."
  [json-response]
  (let [body (if (string? json-response)
               (json/parse-string json-response true)
               json-response)
        row-data (:rowData body)]
    (mapv (fn [row]
            (let [xml-string (nth row 1)
                  parsed-xml (xml/parse (ByteArrayInputStream. (.getBytes xml-string "UTF-8")))
                  json-map (xml-to-json-map parsed-xml)]
              json-map))
          row-data)))



(-> (fetch-memo-by-title "PTK 105/2025 vp")
    (:body)
    (convert-all-xml-to-clj-data)
    (json/generate-string)
    (json/parse-string))

(json/parse-string (json/generate-string (convert-all-xml-to-clj-data (:body (fetch-memo-by-title "PTK 105/2025 vp")))))


(defn fetch-memo-by-title-as-json
  "Fetches a memo by its title. Takes a memo title string and performs a client/get
   to the URL formed by form-url."
  [memo-title]
  (let [memo-url (form-url memo-title)] 
    (->  (client/get memo-url)
        (:body)
        (convert-all-xml-to-clj-data)
        (json/generate-string)
        (json/parse-string))))


(let [result (fetch-memo-by-title-as-json "PTK 105/2025 vp")
      output-file (io/file (System/getProperty "user.home") "tmp" "eduskunta.json")]
  (.mkdirs (.getParentFile output-file))
  (spit output-file (json/generate-string result {:pretty true}))
  (println (str "Output written to: " (.getAbsolutePath output-file))))