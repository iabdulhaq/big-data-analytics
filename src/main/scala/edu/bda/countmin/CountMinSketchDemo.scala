package edu.bda.countmin

import org.apache.spark.sql.SparkSession

import scala.io.StdIn


object CountMinSketchDemo extends App{

  val spark = SparkSession.builder()
    .appName("Count-Min Sketch vs Exact Count (DataFrame)")
    .master("local[*]")
    .getOrCreate()

  import spark.implicits._
  val sc = spark.sparkContext
  sc.setLogLevel("WARN")

  // =========================================================================
  // 1. Load Random Generated Router Traffic (50,000 unique IPs, ~500,000 packets)
  // =========================================================================
  val ipStreamRdd = sc.textFile("data/ips/ips.txt", minPartitions = 4)
  val ipsTotal = ipStreamRdd.count()
  println(f"\nLoad IPs: ${ipsTotal}%,d total packets IPs.")

  // =========================================================================
  // 2. Exact Counting DataFrame (Cached)
  // =========================================================================
  val exactCountsRdd = ipStreamRdd
    .map(ip => (ip, 1))
    .reduceByKey(_ + _)
    .setName("Exact_HashMap_RDD")
    .cache()
  val uniqueCount = exactCountsRdd.count()


  // =========================================================================
  // 3. Count-Min Sketch in ONE Line (No manual merge needed!)
  // =========================================================================
  val eps = 0.0002 // Error tolerance (0.0002 of total stream N)
  val confidence = 0.99  // Confidence = 1 - delta (delta = 0.01)
  val ipDf = ipStreamRdd.toDF("ip")
  val cms = ipDf.stat.countMinSketch("ip", eps, confidence, 42)   //Package org.apache.spark.util.sketch //Class CountMinSketch


  // =========================================================================
  // 4. Compare Actual Cached Memory Sizes (Bytes)
  // =========================================================================
  val storageMap = sc.getRDDStorageInfo.map(info => info.name -> info.memSize).toMap
  val exactMapBytes = storageMap.getOrElse("Exact_HashMap_RDD", 0L)
  val rawCmsSize = cms.toByteArray.length
  val ratio      = if (rawCmsSize > 0) exactMapBytes.toDouble / rawCmsSize else 0.0

  println("\n================ MEMORY COMPARISON ================")
  println(f"CMS Dimensions       : width (w) = ${cms.width()}, depth (d) = ${cms.depth()}")
  println(f"CMS Byte Array       : ${rawCmsSize / 1024.0}%,.2f KB")
  println(f"Exact_Counts_DF      : ${exactMapBytes / 1024.0}%,.2f KB for $uniqueCount%,d unique IPs")
  println(f"Memory Savings       : Exact Map RDD is ${ratio}%.1fx larger than Count-Min Sketch")
  println("=================================================================\n")
  println(f"Max Allowed Abs Error: ${math.ceil(eps * ipsTotal).toInt}\n")

  // =========================================================================
  // 5. Print Top 50 Frequent IPs: Exact vs. Estimated Counts
  // =========================================================================
  val top50 = exactCountsRdd.takeOrdered(50)(Ordering.by(-_._2))

  println("===================== TOP 50 FREQUENT IPS =======================")
  println(f"${"Rank"}%-5s | ${"IP Address"}%-16s | ${"Exact Count"}%12s | ${"CMS Estimate"}%12s | ${"Abs Err"}%8s | ${"Rel Err"}%8s")
  println("-" * 74)

  top50.zipWithIndex.foreach { case ((ip, exactCount), idx) =>
    val estimated = cms.estimateCount(ip)
    val absError  = estimated - exactCount
    val relError  = (absError.toDouble / exactCount) * 100.0
    println(f"${idx + 1}%-5d | $ip%-16s | $exactCount%,12d | $estimated%,12d | $absError%+8d | $relError%7.2f%%")
  }
  println("=================================================================\n")

  println("Press [ENTER] to stop Spark...")
  StdIn.readLine()

  spark.stop()
}













/*
// =========================================================================
// 3. Count-Min Sketch RDD (Linearity: build per partition, then merge)
// =========================================================================
val eps        = 0.001 // Error tolerance (0.1% of total stream N)
val delta      = 0.001 // Failure probability (0.1%)
val confidence = 1.0 - delta // Note: Spark's API takes confidence (1 - delta)
val seed       = 42    // Must be identical across partitions to merge!

  // Build one sketch per partition, then merge them in place
  val mergedCms: CountMinSketch = ipStreamRdd.mapPartitions { iter =>
    val localCms = CountMinSketch.create(eps, confidence, seed)
    iter.foreach(ip => localCms.addString(ip))
    Iterator.single(localCms)
  }.reduce { (cms1, cms2) =>
    cms1.mergeInPlace(cms2)
  }

  // Wrap the merged sketch in a cached RDD so Spark tracks its exact byte size
  val cmsRdd = sc.parallelize(Seq(mergedCms), numSlices = 1)
    .setName("CountMinSketch_RDD")
    .cache()

*/



/*
  // =========================================================================
  // 1. Generate Realistic Router Traffic (50,000 unique IPs, ~500,000 packets)
  // =========================================================================
  val rng = new Random(42)

  // 20 "Heavy Hitter" IPs (e.g., suspicious traffic / DDoS sources)
  val heavyHitters: Seq[String] = (1 to 100).map(i => s"192.168.100.$i")

  // 49,980 normal background IPs
  val normalIps: Vector[String] = (1 to 300000).map { i =>
    val b = (i / 65536) % 256
    val c = (i / 256) % 256
    val d = i % 256
    s"10.$b.$c.$d"
  }.toVector

  // Build packet stream with random duplications
  val heavyPackets = heavyHitters.flatMap { ip =>
    val count = 4000 + rng.nextInt(10000) // 4,000 to 12,000 packets each
    Seq.fill(count)(ip)
  }

  val normalPackets = normalIps.flatMap { ip =>
    val count = 1 + rng.nextInt(30) // 1 to 12 packets each
    Seq.fill(count)(ip)
  }

  val allPackets = rng.shuffle(heavyPackets ++ normalPackets)
  val ipStreamRdd2 = sc.parallelize(allPackets, numSlices = 1)
  ipStreamRdd2.coalesce(1).saveAsTextFile("data/ips2")
  sys.exit()
  println(f"\nGenerated ${allPackets.size}%,d total packets across ${heavyHitters.size + normalIps.size}%,d unique IPs.")*/