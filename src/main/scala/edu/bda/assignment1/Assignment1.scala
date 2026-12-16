package edu.bda.assignment1

import org.apache.spark.sql.SparkSession
import org.apache.spark.rdd.RDD

import scala.collection.mutable

object Assignment1 extends App {
  val spark = SparkSession.builder().master("local[*]").appName("Corpus").getOrCreate()
  val sc = spark.sparkContext
  sc.setLogLevel("ERROR")

  // ---- Paths: change these for your machine ----
  val corpusPath = "data/papers_utf8" // ~1,000 .txt files
  val stopwordsPath = "data/stopwords.txt" // one word per line
  val vocabSize = 5000

  // "paper_0001.txt" from a full path or URI (handles / and \)
  def fileName(p: String): String =
    p.trim.replace("\\", "/").split("/").last

  // ---- Task 1: load ----
  println("\n // ---- Task 1: load ----")
  val raw: RDD[(String, String)] =
    sc.wholeTextFiles(corpusPath, 8)
      .map { case (path, text) => (fileName(path), text) }
  println(s"Number of documents : ${raw.count()}")
  println(s"Number of partitions: ${raw.getNumPartitions}")

  // ---- Task 2: clean ----
  println("\n // ---- Task 2: clean ----")
  val stopSet: Set[String] = sc.textFile(stopwordsPath)
    .map(_.trim.toLowerCase).filter(_.nonEmpty).collect().toSet
  val stopBC = sc.broadcast(stopSet)

  def clean(text: String, stop: Set[String]): Array[String] = {
    // TODO 1: tags -> entities -> lower case -> letters only
    //         -> split -> drop tokens with < 2 letters
    //         -> drop stop words
    // Remove html tags
    text.replaceAll("<[^>]*>", " ")
      // remove entities
      .replaceAll("&[a-zA-Z]+;|&#[0-9]+;", " ")
      // repairing word line breaks (clus- ter) is part of the bonus
      .replaceAll("\\b-\\s+", "")
      .toLowerCase()
      // keep letters only ([^a-z] matches any character that is not a lowercase letter from a to z)
      .replaceAll("[^a-z]", " ").split(" ")
      // drop tokens with < 2 letters & drop stop words & empty spaces
      .filter(t=> !(t.matches("\\s+") || t.length <=  1 || stop.contains(t)))
  }

  val rawTokens: RDD[(String, Array[String])] =
    raw.mapValues(t=>t.split("\\s+"))

  val cleaned: RDD[(String, Array[String])] =
    raw.mapValues(t => clean(t, stopBC.value)).cache()

  //Print the first 15 tokens of one paper of your choice as a sanity check.
  println("The first 15 tokens of one paper as a sanity check:")
  println(cleaned.take(1).map(_._2.take(15).mkString("Array(", ", ", ")")).mkString("|"))

  // ---- Task 3: distinct terms ----
  println("\n // ---- Task 3: distinct terms ----")
  val totalRawTokens: Long = rawTokens.flatMapValues(x=>x).count()
  println(s"Raw tokens (before cleaning): $totalRawTokens")
  spark.time {
    val totalTokens: Long = cleaned.flatMapValues(x=>x).count() // TODO 2
    val distinctTerms: Long = cleaned.flatMapValues(x=>x).map(_._2).distinct().count() // TODO 3
    println(s"Tokens after cleaning   : $totalTokens")
    println(s"Number of distinct terms: $distinctTerms")
  }

  // ---- Task 4: vocabulary of the 5,000 most frequent terms ----
  println("\n // ---- Task 4: vocabulary of the 5,000 most frequent terms ----")
  // TODO 4: word count over the whole corpus
  val termFreq: RDD[(String, Int)] =
    cleaned
      .flatMap(l => l._2)
      .map((_,1))
      .reduceByKey(_+_)
  // TODO 5: sort by (-count, term), then take(vocabSize)
  val topTerms: Array[(String, Int)] = termFreq.sortBy(term =>
    (-term._2, term._1)
  ).take(vocabSize)
  val vocab: Map[String, Int] =
    topTerms.map(_._1).zipWithIndex.toMap
  val vocabBC = sc.broadcast(vocab)
  topTerms.take(20).foreach { case (t, c) =>
    println(f"$t%-15s $c%,d")
  }

  // ---- Task 5: TF-IDF ----
  println("\n // ---- Task 5: TF-IDF ----")
  val N: Long = cleaned.count() // total number of documents
  // TODO 6: number of documents containing each vocab term
  val df: RDD[(String, Int)] = cleaned.mapValues(_.distinct).flatMap(doc => {
    vocabBC.value.keys.filter(doc._2.contains(_)).map((_, 1))
  }).reduceByKey(_+_) // <---- <vocab term, # docs>

  val idf: Map[String, Double] = df
    .mapValues(n => math.log(N.toDouble / n))
    .collectAsMap().toMap
  val idfBC = sc.broadcast(idf)

  private val tfidf: RDD[(String, Map[Int, Double])] =
    cleaned.mapValues { tokens =>
      // TODO 7: count each vocabulary term, divide by
      //   tokens.length, multiply by its idf, and key the
      //   weight by the term's vocabulary index
      val tempMap = mutable.HashMap[String, Double]();
      tokens.foreach(token =>
        if(vocabBC.value.contains(token))
          tempMap.update(token, tempMap.getOrElse(token, 0.0) + 1.0)
      )

      tempMap.map{case (key, value) => (vocabBC.value(key), (value / tokens.length) * idfBC.value(key))}.toMap
    }.cache()


  println("Print the number of non-zero entries and the five largest weights, with their terms, for one paper.")
  val firstTfidfRecord = tfidf.first()
  println(s"Number of Non-Zero entries: ${firstTfidfRecord._2.size}")
  for ((termIndex, termWeight) <- firstTfidfRecord._2.toList.sortBy(termScore => -termScore._2).take(5)) {
    println(s" ${vocab.find(_._2 == termIndex).map(_._1).get} : $termWeight")
  }

  println("A term that appears in every paper (receives idf = 0), if any:")
  println(idfBC.value.filter(_._2 == 0).mkString("[",",","]"))

  val averageNonZeroScoresCount = tfidf.map(_._2).map(x=> x.size).mean()
  println("\n Estimate the memory needed to store all vectors densely and sparsely: and compare it with  in your sparse vectors.")
  println(s"The actual average number of non-zero entries per paper: $averageNonZeroScoresCount")
  println(s"Estimated memory needed to store the vectors densely: ${N * 5000 * 8 / (1024 * 1024)}MB")
  println(s"Estimated memory needed to store the vectors sparsely: ${N * averageNonZeroScoresCount * (8+4) / (1024 * 1024)}MB")

  // ---- Task 6: cosine similarity ----
  println("\n // ---- Task 6: cosine similarity ----")
  // TODO 8
  def cosine(a: Map[Int, Double], b: Map[Int, Double]): Double = {
    var dotProduct: Double = 0
    var magnitudeA: Double = 0
    var magnitudeB: Double = 0
    a.foreach(i => {
      if(b.contains(i._1))
        dotProduct = dotProduct + b(i._1) * i._2
      magnitudeA += i._2 * i._2
    })
    b.foreach(i => {
      magnitudeB += i._2 * i._2
    })
    dotProduct/(math.sqrt(magnitudeA) * math.sqrt(magnitudeB))
  }

  def similarity(pathA: String, pathB: String): Option[Double] = {
    val fileA = fileName(pathA)
    val fileB = fileName(pathB)
    // TODO 9: fileName -> tfidf.lookup -> cosine
    try {
      val fileA_score = tfidf.filter(_._1 == fileA).first()
      val fileB_score = tfidf.filter(_._1 == fileB).first()
      Some(cosine(fileA_score._2, fileB_score._2))
    } catch {
      case e: Exception => println(e.getMessage)
      Some(-1)
    }
  }

  var running = true
  while (running) {
    print("Paper A path (or 'exit'): ")
    val a = scala.io.StdIn.readLine()
    if (a == null || a.trim == "exit") running = false
    else {
      print("Paper B path            : ")
      val b = scala.io.StdIn.readLine()
      similarity(a, b).foreach { s =>
        if(s != -1) println(f"cosine(${fileName(a)}, ${fileName(b)}) = $s%.4f")
      }
    }
  }
}