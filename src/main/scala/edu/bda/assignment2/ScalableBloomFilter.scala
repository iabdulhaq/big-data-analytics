package edu.bda.assignment2

import org.apache.spark.SparkContext
import org.apache.spark.rdd.RDD

import scala.collection.mutable.ListBuffer

// Task 4: Handling Capacity Overflow
class ScalableBloomFilter(
                           val sc: SparkContext,
                           val m: Long = 1000L, // Expected number of items
                           val max_fp: Double = 0.01, // Desired max false positive probability
                           val bytesPerPartition: Int = 1024 // Renamed for clarity: number of bytes per partition
                 ) {

  private val filters = ListBuffer[BloomFilter](
    new BloomFilter(sc, BloomFilterConfigs(m, max_fp, bytesPerPartition))
  )

  // Helper Function: Insert into the Scalable Bloom Filter
  def insertBatch(items: RDD[String]): Unit = {
    val currentFilter = filters.last

    // Check if the current active filter is full
    if (currentFilter.hasReachedMaxFp) {
      val newFpRate = currentFilter.configs.max_fp * 0.5
      println(s"Current filter reached max_fp (${currentFilter.configs.max_fp}). " +
        s"Appending new filter with max_fp: $newFpRate")

      // Create the new, stricter filter and append it to the list
      val newFilter = new BloomFilter(sc, BloomFilterConfigs(currentFilter.configs.m, newFpRate, currentFilter.configs.bytesPerPartition))
      filters += newFilter

      // Insert into the newly created filter
      newFilter.insertBatch(items)
    } else {
      // Insert into the existing filter
      currentFilter.insertBatch(items)
    }
  }

  // Lookup across all filters
  def lookup(item: String): Boolean = {
    // An item is "present" if ANY of the filters in the list return true
    filters.exists(filter => filter.lookup(item))
  }

  def currentFP(): Double = {
    filters.last.currentFp()
  }

  def currentConfig(): BloomFilterConfigs = {
    filters.last.configs
  }
}