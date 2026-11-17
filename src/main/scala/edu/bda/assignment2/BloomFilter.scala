package edu.bda.assignment2

import org.apache.spark.SparkContext
import org.apache.spark.rdd.RDD
import org.apache.spark.HashPartitioner
import scala.util.hashing.MurmurHash3

class BloomFilter(val sc: SparkContext,
                  val configs: BloomFilterConfigs) {

  private val partitioner = new HashPartitioner(configs.numPartitions)

  //Task 2: Implement the Distributed Bloom Filter
  private def initialize(): RDD[(Int, Array[Byte])] = {
    val numPartitions = configs.numPartitions
    val nBytes = configs.nBytes
    val bytesPerChunk = configs.bytesPerPartition

    // Initialize bloom filter bits RDD
    // Each partition contains:
    //  - A partition index
    //  - An array of bytes which its size equals to bytesPerPartition
    sc.range(0, numPartitions, step = 1, numSlices = numPartitions)
      .map { i =>
        val partitionId = i.toInt
        val arraySize = if (partitionId == numPartitions - 1) {
          (nBytes - (partitionId * bytesPerChunk)).toInt
        } else {
          bytesPerChunk
        }
        (partitionId, new Array[Byte](arraySize))
      }
      .partitionBy(partitioner)
      .cache()
  }

  def insertBatch(items: RDD[String]): Unit = {
    val k = configs.k
    val nBits = configs.nBits
    val bytesPerChunk = configs.bytesPerPartition

    // 1. Group masks by ChunkId and LocalByteIndex, combining them with Bitwise OR
    val aggregatedMasks: RDD[(Int, Map[Int, Byte])] = items
      .flatMap(item => Utils.getMasks(item, k, nBits, bytesPerChunk))
      // Group by (ChunkId, LocalByteIndex) to combine masks for the exact same byte
      .map { case (chunkId, localIdx, mask) => ((chunkId, localIdx), mask) }
      .reduceByKey((m1, m2) => (m1 | m2).toByte)
      // Now group by ChunkId so we can join it with our Array[Byte] RDD
      .map { case ((chunkId, localIdx), mask) => (chunkId, (localIdx, mask)) }
      .groupByKey(partitioner)
      .mapValues(_.toMap)

    val prevRdd = bitsRdd

    // 2. Join the updates with the existing byte arrays
    bitsRdd = bitsRdd
      .leftOuterJoin(aggregatedMasks, partitioner)
      .mapValues { case (currentArray, updatesOpt) =>
        updatesOpt match {
          case Some(updates) =>
            // Clone the array so we don't mutate state in place (violates RDD immutability)
            val newArray = currentArray.clone()
            updates.foreach { case (localIdx, mask) =>
              newArray(localIdx) = (newArray(localIdx) | mask).toByte
            }
            newArray
          case None =>
            currentArray
        }
      }
      .cache()

    bitsRdd.count()
    prevRdd.unpersist()
  }

  // Task 3: Lookup Facility
  def lookup(item: String): Boolean = {
    val requiredMasks = Utils.getMasks(item, configs.k, configs.nBits, configs.bytesPerPartition)
      .groupBy(_._1) // Group by ChunkId
      .map { case (chunkId, masks) =>
        // Convert to Map[LocalByteIdx -> CombinedMask]
        val localMasks = masks.groupBy(_._2).map { case (localIdx, m) =>
          (localIdx, m.map(_._3).foldLeft(0.toByte)((a, b) => (a | b).toByte))
        }
        (chunkId, localMasks)
      }

    val broadcastMasks = sc.broadcast(requiredMasks)

    val matchedParts = bitsRdd
      .filter { case (chunkId, currentArray) =>
        broadcastMasks.value.get(chunkId) match {
          case Some(requiredLocalMasks) =>
            // Check if every required bit in this chunk is present in the current array
            requiredLocalMasks.forall { case (localIdx, mask) =>
              ((currentArray(localIdx) & 0xFF) & (mask & 0xFF)) == (mask & 0xFF)
            }
          case None => false // This chunk doesn't have any of the bits we need
        }
      }
      .count()

    broadcastMasks.destroy()

    // If the number of matching chunks equals the number of chunks we needed to check, it's a match
    matchedParts == requiredMasks.size
  }

  /**
   * Calculates the current false positive probability based on the
   * actual number of bits currently set to 1 in the RDD.
   */
  def currentFp(): Double = {
    // Count the total number of 1-bits across all bytes in the distributed RDD
    val setBitsCount = bitsRdd.flatMap { case (_, chunkBytes) =>
      // Integer.bitCount efficiently counts the number of 1s in the byte's binary representation
      // We mask with 0xFF to prevent sign-extension issues with Scala's signed Bytes
      chunkBytes.map(currentByte => Integer.bitCount(currentByte & 0xFF).toDouble)
    }.sum() // sum() triggers an action and returns a Double

    // Formula: (set_bits / total_bits) ^ k
    math.pow(setBitsCount / configs.nBits.toDouble, configs.k)
  }

  def hasReachedMaxFp: Boolean = {
    currentFp() >= configs.max_fp
  }

  private var bitsRdd: RDD[(Int, Array[Byte])] = initialize()
}


/**
 * Helper: Maps a string to required updates.
 * Returns a sequence of (ChunkId, LocalByteIndex, BitMask)
 */
object Utils extends Serializable{
  def getMasks(item: String, k: Int, nBits: Long, bytes_per_chunk: Int): Seq[(Int, Int, Byte)] = {
    val hash1 = MurmurHash3.stringHash(item, 0)
    val hash2 = MurmurHash3.stringHash(item, 1000003) // use large prime number

    (0 until k).map { i =>
      val combinedHash = hash1.toLong + (i.toLong * hash2.toLong)
      val bitIdx = (combinedHash & Long.MaxValue) % nBits

      val globalByteIdx = bitIdx / 8
      val bitPos = (bitIdx % 8).toInt

      val chunkId = (globalByteIdx / bytes_per_chunk).toInt
      val localByteIdx = (globalByteIdx % bytes_per_chunk).toInt
      val mask = (1 << bitPos).toByte

      (chunkId, localByteIdx, mask)
    }
  }
}