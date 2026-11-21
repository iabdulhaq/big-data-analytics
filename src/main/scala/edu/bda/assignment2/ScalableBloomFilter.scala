package edu.bda.assignment2

import org.apache.spark.SparkContext
import org.apache.spark.rdd.RDD

import scala.collection.mutable.ListBuffer

// Task 4: Handling Capacity Overflow
class ScalableBloomFilter(
                           val sc: SparkContext,
                           val m: Long,
                           val max_fp: Double,
                           val bytesPerPartition: Int,
                           val fp_preserving_ratio: Float = 0.5F
                         ) {

  println("Initializing a Scalable Bloom Filter with the following configurations:")
  println(s"Expected Number of Items (m):\t\t$m item")
  println(s"Max False Positive Rate (fp):\t\t$max_fp")
  println(s"Bytes Per Partition:\t$bytesPerPartition byte (${bytesPerPartition/1024}KB)")

  private def calcTargetFP(max_fp: Double) = max_fp * (fp_preserving_ratio)

  val filters = ListBuffer[BloomFilter](
    new BloomFilter(sc, BloomFilterConfigs(m, max_fp * (1 - fp_preserving_ratio), bytesPerPartition))
  )

  // Assignment-Task 4: Handling Capacity Overflow
  // Insert into the Scalable Bloom Filter
  def insertBatch(items: RDD[String]): Unit = {
    val indexedBatch = items.zipWithIndex().cache()
    val totalIncoming = indexedBatch.count()

    if (totalIncoming == 0) {
      indexedBatch.unpersist()
      return
    }

    val activeFilter = filters.last
    val remainingCapacity = activeFilter.configs.m - activeFilter.insertedCount

    println("Checking for insert:")
    println(s"incoming:\t $totalIncoming")
    println(s"remaining:\t $remainingCapacity")
    println(s"current fp:\t ${activeFilter.currentFP()}")

    if (totalIncoming <= remainingCapacity) {
      // 100% fits within current filter
      activeFilter.insertBatch(indexedBatch.map(_._1), totalIncoming)
    } else {
      // Split logic using zipWithIndex to avoid pulling data to the Driver
      val batchFit = indexedBatch
        .filter { case (_, idx) => idx < remainingCapacity }
        .map { case (item, _) => item }

      val batchOverflow = indexedBatch
        .filter { case (_, idx) => idx >= remainingCapacity }
        .map { case (item, _) => item }

      // Fill and seal the current active filter
      if (remainingCapacity > 0) {
        activeFilter.insertBatch(batchFit, remainingCapacity)
      }

      // Calculate sizes for the new Filter to
      val overflowCount = totalIncoming - remainingCapacity
      // Minimum size prevents creating very small filters
      val newM = math.max(overflowCount, m)
      val newFp = calcTargetFP(activeFilter.configs.max_fp)

      println(s"INFO: **ADDING** new filter with Capacity: $newM, target FPR: $newFp")

      val newFilter = new BloomFilter(sc, BloomFilterConfigs(newM, newFp, bytesPerPartition))
      filters += newFilter

      newFilter.insertBatch(batchOverflow, overflowCount)
    }

    indexedBatch.unpersist()
  }

  // Lookup across all filters
  // An item is "present" if ANY of the filters in the list return true
  def lookup(item: String): Boolean = {
    filters.exists(filter => filter.lookup(item))
  }

  def batchLookup(itemsRDD: RDD[String]): Map[String, Boolean] = {
    filters.flatMap(filter => filter.batchLookup(itemsRDD))
      .groupBy(_._1)
      .view.mapValues(_.map(_._2).reduce(_ || _))
      .toMap
  }

  def currentFP(): Double = {
    filters.map(_.currentFP()).sum
  }

  def currentFPFromBits(): Double = {
    filters.map(_.currentFpFromBits()).sum
  }

  def printSystemStatus(): Unit = {
    println("\n" + "=" * 130)
    println("SCALABLE BLOOM FILTER - STATUS REPORT")
    println("=" * 130)

    // Global System Stats
    println(f"Total Active Filters : ${filters.length}")
    println(f"Global FPR (Formula) : ${currentFP()}%.8f")
    println(f"Global FPR (Bits)    : ${currentFPFromBits()}%.8f")
    println("-" * 130)

    // Table Header
    val header = f"${"ID"}%-3s | ${"Capacity (m)"}%-13s | ${"Inserted"}%-13s | ${"Usage"}%-8s | ${"Bits (n)"}%-20s | ${"Hashes (k)"}%-10s | ${"Target FPR"}%-12s | ${"Actual FPR"}%-12s | ${"Partitions"}%-10s"
    println(header)
    println("-" * 130)

    // Individual Filter Stats
    filters.zipWithIndex.foreach { case (filter, idx) =>
      val usage = (filter.insertedCount.toDouble / filter.configs.m) * 100
      val currFpr = filter.currentFP()
      val parts = filter.bitsRdd.getNumPartitions

      println(f"$idx%-3d | ${filter.configs.m}%-13d | ${filter.insertedCount}%-13d | $usage%7.3f%% | ${filter.configs.nBits}%-20d | ${filter.configs.k}%-10d | ${filter.configs.max_fp}%.10f | $currFpr%.10f | $parts%-10d")
    }
    println("=" * 130 + "\n")
  }
}