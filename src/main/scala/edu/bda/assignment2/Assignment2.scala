package edu.bda.assignment2

import java.util.UUID

import org.apache.spark.sql.SparkSession
import org.apache.spark.SparkContext

object Assignment2 extends App {

    // Define default values
     val DefaultM: Long = 1000L           // 1 million items
     val DefaultFP: Double = 0.01          // 1% false positive rate
     val DefaultBytesPerPartition: Int = 1024 //104857600 // 100 MB

    private var sc: SparkContext = _
    private var scalableBloomFilter: ScalableBloomFilter = _
    try {
        /**
         * * Before inserting any data, your program should accept the following input parameters:
         * *  1. Expected number of items (m) to be inserted into the Bloom filter.
         * *  2. Maximum allowed false positive probability (p).
         * *  3. Maximum number of records per partition (node) — this defines how RDD partitions should be distributed.*/
        // args.lift(index) returns Some(value) if the index exists, or None if it doesn't.
        val m = args.lift(0).map(_.toLong).getOrElse(DefaultM)
        val max_fp = args.lift(1).map(_.toDouble).getOrElse(DefaultFP)
        val bytesPerPartition = args.lift(2).map(_.toInt).getOrElse(DefaultBytesPerPartition)

        // Validate the inputs
        //require(m > 0, "Expected number of items (m) must be greater than 0.")
        //require(max_fp > 0.0 && max_fp < 1.0, "False positive probability (p) must be between 0.0 and 1.0 exclusive.")
        //require(bytesPerPartition > 0, "Maximum bytes per partition must be greater than 0.")

        val spark = SparkSession.builder()
          .appName("ScalableSparkBloomFilter")
          .master("local[*]")
          .getOrCreate()

        sc = spark.sparkContext
        sc.setLogLevel("WARN")

        scalableBloomFilter = new ScalableBloomFilter(sc, m, max_fp, bytesPerPartition)


        // Task 1: Create a Large Set of Unique Items
        val itemsRDD = sc.range(start = 0L, end = m, step = 1L, numSlices = Math.ceil(m.toDouble/bytesPerPartition).toInt)
          .map(_ => UUID.randomUUID().toString).cache()
        itemsRDD.take(10).foreach(println)
        scalableBloomFilter.insertBatch(itemsRDD)


        println("First batch insertion...")
        val batch1 = sc.parallelize(Seq("apple", "banana", "cherry","apple7", "banana4", "cherry2"))
        scalableBloomFilter.insertBatch(batch1)

        println(f"Current FP rate: ${scalableBloomFilter.currentFP()}%.6f (Max allowed: ${scalableBloomFilter.currentConfig().max_fp})")

        println("\nSecond batch insertion...")
        val batch2 = sc.parallelize(Seq("date", "elderberry", "fig"))
        scalableBloomFilter.insertBatch(batch2)

        println(f"Current FP rate: ${scalableBloomFilter.currentFP()}%.6f (Max allowed: ${scalableBloomFilter.currentConfig().max_fp})")

        // Test Lookups
        println("\n--- Scalable Lookup Results ---")
        println(s"Lookup 'apple' (from batch 1): ${scalableBloomFilter.lookup("apple")}")
        println(s"Lookup 'fig' (from batch 2): ${scalableBloomFilter.lookup("fig")}")
        println(s"Lookup 'grape' (never inserted): ${scalableBloomFilter.lookup("grape")}")

        var running = true
        while (running) {
            print("Lookup (or 'exit'): ")
            val a = scala.io.StdIn.readLine()
            if (a == null || a.trim == "exit") running = false
            else {
                println(s"Lookup $a (from batch 1): ${scalableBloomFilter.lookup(a)}")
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



}



