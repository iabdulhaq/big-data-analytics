package edu.bda.assignment2

import org.apache.spark.SparkContext
import org.apache.spark.rdd.RDD
import org.apache.spark.HashPartitioner
import scala.util.hashing.MurmurHash3

class BloomFilter(val sc: SparkContext,
                  val configs: BloomFilterConfigs) {

  // Use this var to track the number of items inserted/hashed inside the filter bit array
  var insertedCount: Long = 0L

  // Use this partitioner as a shared partitioner between bitsRDD and itemsRDD
  private val partitioner = new HashPartitioner(configs.numPartitions)

  // Assignment-Task 2: Implement the Distributed Bloom Filter
  private def initialize(): RDD[(Int, Array[Byte])] = {
    val numPartitions = configs.numPartitions
    val nBytes = configs.nBytes
    val bytesPerChunk = configs.bytesPerPartition

    // Initialize bloom filter bitsRDD
    // Each partition contains: (A partition index, An array of bytes which its size equals to bytesPerPartition)
    sc.range(0, numPartitions, 1, numPartitions)
      .map (i =>{
        val partitionId = i.toInt
        val arraySize = if (partitionId == numPartitions - 1) {
          (nBytes - (partitionId * bytesPerChunk)).toInt
        } else {
          bytesPerChunk
        }
        (partitionId, new Array[Byte](arraySize))
    })
      .partitionBy(partitioner)
      .cache()
  }

  def insertBatch(items: RDD[String], itemsCount: Long): Unit = {
    val k = configs.k
    val nBits = configs.nBits
    val bytesPerPartition = configs.bytesPerPartition

    // Generating the bits mask out of the items rdd
    /*val aggregatedMasks: RDD[(Int, Array[Byte])] = items
      .flatMap(item => Utils.getMasks(item, k, nBits, bytesPerPartition)) // Returns (chunkId, localIdx, mask)
      .map { case (chunkId, localIdx, mask) => ((chunkId, localIdx), mask) }
      .reduceByKey((maskA, maskB) => { (maskA | maskB).toByte})
      .map { case ((chunkId, localIdx), mask) => (chunkId, Map(localIdx -> mask)) }
      .reduceByKey(partitioner, (map1, map2) => map1 ++ map2)
      .mapValues( maskMap => {
        val maskArray = new Array[Byte](bytesPerPartition)
        maskMap.foreach { case (idx, mask) =>
          maskArray(idx) = mask
        }
        maskArray
      })*/

    // Enhanced Version for generating the bits mask out of the items rdd
    // the final rdd of this transformation will indicate which bit we need to turn on in each partition
    val aggregatedMasks: RDD[(Int, Array[Byte])] = items
      .flatMap(item => Utils.hashItem(item, k, nBits, bytesPerPartition)) // Returns hashed masks (chunkId, localIdx, mask)
      .map { case (chunkId, localIdx, mask) => (chunkId, (localIdx, mask)) }
      .aggregateByKey(
        // Allocate an empty array for each partition on each partition
        new Array[Byte](bytesPerPartition),
        partitioner
      )(
        // seqOp (Runs on locally on Worker): Update the array in-place with the local item
        seqOp = (localArray, update) => {
          val (localIdx, mask) = update
          localArray(localIdx) = (localArray(localIdx) | mask).toByte
          localArray
        },
        // combOp (Runs during Shuffle/Merge): Merge two full arrays from different workers
        combOp = (array1, array2) => {
          // Extremely fast CPU-cache friendly loop
          for (i <- array1.indices) {
            array1(i) = (array1(i) | array2(i)).toByte
          }
          array1
        }
      )

    // keep a pointer to the previous rdd to clean the cached memory
    // after inserting the hashed masks and generate new RDD
    val prevRdd = bitsRdd

    // Join and apply bitwise OR between the aggregated masks and the existing bloom filter array
    bitsRdd = bitsRdd
      .leftOuterJoin(aggregatedMasks)
      .mapValues { case (currentArray, newArrayOpt) =>
        newArrayOpt match {
          case Some(newArray) =>
            val updatedArray = currentArray.clone()
            for (i <- updatedArray.indices) {
              updatedArray(i) = (updatedArray(i) | newArray(i)).toByte
            }
            updatedArray
          case None =>
            currentArray
        }
      }
      .cache()

    bitsRdd.count() // trigger an action to update the rdd and cache it so next lookup action will be fast
    prevRdd.unpersist() // clear prevRDD cache

    insertedCount += itemsCount
  }

  // Assignment-Task 3: Lookup Facility
  def lookup(item: String): Boolean = {
    val requiredMasks = Utils.hashItem(item, configs.k, configs.nBits, configs.bytesPerPartition)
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

  def batchLookup(items: RDD[String]): Array[(String, Boolean)] = {
    val k = configs.k
    val nBits = configs.nBits
    val bytesPerPartition = configs.bytesPerPartition

    // Format: RDD[(chunkId, (item, localIdx, mask))]
    val queries = items.flatMap { item =>
      Utils.hashItem(item, k, nBits, bytesPerPartition).map {
        case (chunkId, localIdx, mask) => (chunkId, (item, localIdx, mask))
      }
    }

    bitsRdd
      .join(queries)
      .map { case (chunkId, (chunkArray, (item, localIdx, mask))) =>
        val bitFound = ((chunkArray(localIdx) & 0xFF) & (mask & 0xFF)) == (mask & 0xFF)
        (item, bitFound)
      }
      .reduceByKey(_ && _)
      .collect()
  }

  /**
   * Calculates the current false positive probability based on the
   * actual number of bits currently set to 1 in the RDD.
   * Formula: (set_bits / total_bits) pow k
   **/
  def currentFpFromBits(): Double = {
    // Count the total number of 1-bits across all bytes in the distributed RDD
    val setBitsCount = bitsRdd.flatMap { case (_, chunkBytes) =>
      // Integer.bitCount efficiently counts the number of 1s in the byte's binary representation
      // We mask with 0xFF to prevent sign-extension issues with Scala's signed Bytes
      chunkBytes.map(currentByte => Integer.bitCount(currentByte & 0xFF).toDouble)
    }.sum()

    math.pow(setBitsCount / configs.nBits.toDouble, configs.k)
  }

  /**
   * Driver-side calculation based on the theoretical formula:
   * Formula: (1 - e^(-k * n / m)) ^ k
   * Does NOT trigger a Spark job.
   */
  def currentFP(): Double = {
    if (insertedCount == 0) return 0.0
    val exponent = -1.0 * configs.k * insertedCount / configs.nBits
    math.pow(1.0 - math.exp(exponent), configs.k)
  }

  var bitsRdd: RDD[(Int, Array[Byte])] = initialize()
}


/**
 * Helper: Maps a string to required updates (tell us which bits we need to turn them one for each string).
 * Returns a sequence of (ChunkId, LocalByteIndex, BitMask)
 * TODO: support object hashing not only strings
 */
object Utils extends Serializable{
  def hashItem(item: String, k: Int, nBits: Long, bytes_per_chunk: Int): Seq[(Int, Int, Byte)] = {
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