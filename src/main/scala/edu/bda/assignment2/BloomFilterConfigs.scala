package edu.bda.assignment2

/**
 * Based on the provided m, max_fp and bytesPerPartition parameters, this config class should:
 * - Compute the optimal Bloom filter size (n) in bits.
 * - Compute the optimal number of hash functions (k).
 * - Compute the required number of RDD partitions, based on the record limit per node.
 **/
case class BloomFilterConfigs(m: Long, max_fp: Double, bytesPerPartition: Int) {

  // Formula: n = -m * ln(fp) / (ln(2)^2)
  private val exactBitsNumber: Long = math.ceil(-(m * math.log(max_fp)) / math.pow(math.log(2), 2)).toLong
  // Formula: k = (n / m) * ln(2)
  val k: Int = math.round((exactBitsNumber.toDouble / m) * math.log(2)).toInt

  val nBits: Long = math.ceil(exactBitsNumber * 1.02).toLong
  val nBytes: Long = math.ceil(nBits.toDouble / 8.0).toLong

  val numPartitions: Int = math.ceil(nBytes.toDouble / bytesPerPartition).toInt

  /*println("\n----------- New Bloom Filter Configs Added -----------")
  println(s"Expected Items (m):\t $m item")
  println(s"Bytes Per Partition:\t $bytesPerPartition byte")
  println(s"Max False Positive Rate:\t $max_fp")
  println(s"Bloom Filter Size (bits):\t $nBits bit")
  println(s"Bloom Filter Size (bytes):\t $nBytes byte")
  println(s"Hash Functions Count (k):\t $k")
  println(s"Number of Partitions:\t $numPartitions")
  println("--------------------------------------------------------\n")*/
}
