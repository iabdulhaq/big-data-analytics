package edu.bda.assignment2

import org.apache.spark.sql.SparkSession
import org.apache.spark.SparkContext
import org.apache.spark.rdd.RDD

object Assignment2 extends App {

    private val DefaultM: Long = 250000L
    private val DefaultFP: Double = 0.01
    private val DefaultBytesPerPartition: Int = 10 * 1024 // = 10KB
    private var sc: SparkContext = _
    private var scalableBloomFilter: ScalableBloomFilter = _

    try {
        /** Per Assignment Instructions:
         * * Before inserting any data, your program should accept the following input parameters:
         * *  1. Expected number of items (m) to be inserted into the Bloom filter.
         * *  2. Maximum allowed false positive probability (p).
         * *  3. Maximum number of records per partition (node) — this defines how RDD partitions should be distributed.*/
        val m = args.lift(0).map(_.toLong).getOrElse(DefaultM)
        val max_fp = args.lift(1).map(_.toDouble).getOrElse(DefaultFP)
        val bytesPerPartition = args.lift(2).map(_.toInt).getOrElse(DefaultBytesPerPartition)

        //Initialize Spark Session And Context
        val spark = SparkSession.builder()
          .appName("ScalableSparkBloomFilter")
          .master("local[*]")
          .getOrCreate()
        sc = spark.sparkContext
        sc.setLogLevel("ERROR")

        //Create New ScalableBloomFilter with the user provided parameters in the args array
        scalableBloomFilter = new ScalableBloomFilter(sc, m, max_fp, bytesPerPartition)

        // Assignment-Task 1: Create a Large Set of Unique Items
        // Generate a random set of UUIDs and save it to a txt file
        // sc.range(start = 0L, end = 2000000, step = 1L, numSlices = Math.ceil(m.toDouble/bytesPerPartition).toInt) .map(_ => UUID.randomUUID().toString).coalesce(1).saveAsTextFile("data/items200.txt")
        // sys.exit()

        //Read Random Items
        val fruitsRDD = sc.textFile("data/bloom_filter/fruits.txt").map(_.toLowerCase())
        val itemsRDD = sc.textFile("data/bloom_filter/2_million_items.txt")
        val splits = itemsRDD.randomSplit(weights=Array(0.25, 0.6, 0.1, .05), seed=42)
        val items500RDD = splits(0)     //   500,000
        val items1200RDD = splits(1)    // 1,200,000
        val items200RDD = splits(2)     //   200,000
        val notInsertedRDD = splits(3)  //   100,000

        scalableBloomFilter.printSystemStatus()
        insertWithReport("Insert 500,000 Random Items", scalableBloomFilter, items500RDD)
        scalableBloomFilter.printSystemStatus()
        insertWithReport("Insert 1,200,000 Random Items", scalableBloomFilter, items1200RDD)
        scalableBloomFilter.printSystemStatus()
        insertWithReport("Insert 200,000 Random Items", scalableBloomFilter, items200RDD)
        scalableBloomFilter.printSystemStatus()
        insertWithReport("Insert 100 Random Items", scalableBloomFilter, fruitsRDD)
        scalableBloomFilter.printSystemStatus()

        println(s"\n====================== Testing Lookup Functionality ======================")
        println(s"Lookup 'apple': ${scalableBloomFilter.lookup("apple")}")
        println(s"Lookup 'fig': ${scalableBloomFilter.lookup("fig")}")
        println(s"Lookup 'manga': ${scalableBloomFilter.lookup("manga")}")
        println(s"============================================================================\n")

        lookupWithStatistics("", scalableBloomFilter, notInsertedRDD)

        var running = true
        while (running) {
            print("Lookup (or 'exit'): ")
            val a = scala.io.StdIn.readLine()
            if (a == null || a.trim == "exit") running = false
            else {
                println(s"Lookup $a: ${scalableBloomFilter.lookup(a)}")
            }
        }

        spark.stop()

    } catch {
        case _: NumberFormatException =>
            System.err.println("Error: Invalid argument type. Please ensure 'm' is a Long, 'p' is a Double, and 'bytes_per_partition' is an Int.")
            sys.exit(1)
        case e: IllegalArgumentException =>
            System.err.println(s"Validation Error: ${e.getMessage}")
            sys.exit(1)
    }

    private def insertWithReport(name: String, filter: ScalableBloomFilter, dataRdd: RDD[String]): Unit = {
        println(s"\n====================== RUNNING INSERTING TASK: $name ======================")
        val start = System.currentTimeMillis()
        filter.insertBatch(dataRdd)
        val duration = System.currentTimeMillis() - start
        println(s"Operation finished in $duration ms")
        println(s"============================================================================\n")
    }


    private def lookupWithStatistics(
                                 name: String,
                                 filterManager: ScalableBloomFilter,
                                 negativeTestCases: RDD[String]
                               ): Unit = {
        println(s"\n====================== RUNNING LOOKUP STATS: $name ======================")

        val totalTests = negativeTestCases.count()
        var falsePositives = 0

        println(s"Starting lookup test for $totalTests known absent items...")

        val start = System.currentTimeMillis()

        val resultsMap = scalableBloomFilter.batchLookup(negativeTestCases)
        var counter = 0;
        for ((item, value) <- resultsMap) {
            // If lookup returns true for an item we NEVER inserted, it's a False Positive
            if (value) {
                if(counter < 10){
                    println(s"Item ($item) was never inserted, but it was marked by the filter as present.")
                    counter += 1
                }
                falsePositives += 1
            }
        }

        val duration = System.currentTimeMillis() - start
        val averageLookupTime = duration.toDouble / totalTests

        // Calculate Observed vs Expected FPR
        val observedFpr = falsePositives.toDouble / totalTests
        val expectedFpr = filterManager.filters.head.configs.max_fp*2

        println("\n--- Lookup Execution Timing ---")
        println(s"Total Time for $totalTests lookups : $duration ms")
        println(f"Average Time per lookup   : $averageLookupTime%.2f ms")

        println("\n--- False Positive Statistics ---")
        println(s"Total True Negatives (Correct)   : ${totalTests - falsePositives}")
        println(s"Total False Positives (Errors)   : $falsePositives")
        println(f"Target Expected FPR              : $expectedFpr%.6f (${expectedFpr * 100}%.4f%%)")
        println(f"Actual Observed FPR              : $observedFpr%.6f (${observedFpr * 100}%.4f%%)")

        if (observedFpr <= expectedFpr) {
            println("--> Observed FPR is below the max FPR.")
        } else {
            println("--> Observed FPR is above the max FPR.")
        }
        println(s"============================================================================\n")
    }
}



