package edu.bda.project.spark

import java.util.PriorityQueue
import org.apache.spark.sql.expressions.Aggregator
import org.apache.spark.sql.{Encoder, Encoders}
import org.apache.spark.util.sketch.CountMinSketch
import scala.collection.mutable


// Represent Complete Window Aggregation Result
case class TopKCmsResult(total_edits: Long, cms_binary: Array[Byte], candidates: Seq[Candidate])

// Represent one of the top-k editors
case class Candidate(name: String, count: Long)
  extends Comparable[Candidate] {
  // Natural ascending order on count -> java.util.PriorityQueue acts as a Min-Heap
  override def compareTo(other: Candidate): Int =
    java.lang.Long.compare(this.count, other.count)
}

class AggregationBuffer(var cms: CountMinSketch, var counts: mutable.HashMap[String, Long])
  extends Serializable {

  // No-arg constructor for Kryo
  def this() = this(null, mutable.HashMap.empty)

  // Rebuilt lazily after deserialization so we never serialize the heap twice
  @transient private var minHeap: PriorityQueue[Candidate] = _

  private def ensureHeap(): PriorityQueue[Candidate] = {
    if (minHeap == null) {
      minHeap = new PriorityQueue[Candidate](math.max(16, counts.size))
      counts.foreach { case (name, count) =>
        minHeap.add(Candidate(name, count))
      }
    }
    minHeap
  }

  def resetHeap(): Unit = {
    minHeap = null
  }

  def updateTopK(item: String, est: Long, capacity: Int): Unit = {
    // 1. Item already tracked: update latest CMS estimate in O(1); heap refreshes lazily on eviction
    if (counts.contains(item)) {
      counts.put(item, est)
      return
    }

    val heap = ensureHeap()

    // 2. Heap not full yet: insert directly
    if (counts.size < capacity) {
      counts.put(item, est)
      heap.add(Candidate(item, est))
      return
    }

    // 3. Refresh any stale entries at the root until the true minimum is on top
    while (!heap.isEmpty && heap.peek().count < counts(heap.peek().name)) {
      val stale = heap.poll()
      heap.add(Candidate(stale.name, counts(stale.name)))
    }

    // 4. Replace minimum if the new item has a higher CMS estimate
    if (!heap.isEmpty && est > heap.peek().count) {
      val evicted = heap.poll()
      counts.remove(evicted.name)
      counts.put(item, est)
      heap.add(Candidate(item, est))
    }
  }
}

class TopKCmsAggregator(
                         eps: Double,
                         confidence: Double,
                         seed: Int,
                         topK: Int,
                         heapCapacity: Int
                       ) extends Aggregator[String, AggregationBuffer, TopKCmsResult] {

  require(topK > 0, "topK must be > 0")
  require(heapCapacity >= topK, "heapCapacity must be >= topK")

  override def zero: AggregationBuffer =
    new AggregationBuffer(
      cms = CountMinSketch.create(eps, confidence, seed),
      counts = mutable.HashMap.empty[String, Long]
    )

  override def reduce(buffer: AggregationBuffer, item: String): AggregationBuffer = {
    if (item == null || item.isEmpty) return buffer

    buffer.cms.addString(item)
    val est = buffer.cms.estimateCount(item)
    buffer.updateTopK(item, est, heapCapacity)
    buffer
  }

  override def merge(b1: AggregationBuffer, b2: AggregationBuffer): AggregationBuffer = {
    // 1. Merge sketches linearly
    b1.cms.mergeInPlace(b2.cms)

    // 2. Union candidate keys and re-score every key against the merged CMS
    val allKeys = b1.counts.keySet ++ b2.counts.keySet
    val mergedTop = allKeys.iterator
      .map(k => Candidate(k, b1.cms.estimateCount(k)))
      .toArray
      .sortBy(-_.count)
      .take(heapCapacity)

    b1.counts.clear()
    mergedTop.foreach(c => b1.counts.put(c.name, c.count))
    b1.resetHeap()
    b1
  }

  override def finish(buffer: AggregationBuffer): TopKCmsResult = {
    // Re-query final CMS counts so stored candidate counts match cms_binary exactly
    val topCandidates = buffer.counts.keysIterator
      .map(k => Candidate(k, buffer.cms.estimateCount(k)))
      .toSeq
      .sortBy(-_.count)
      .take(topK)

    TopKCmsResult(
      total_edits = buffer.cms.totalCount(),
      cms_binary = buffer.cms.toByteArray(),
      candidates = topCandidates
    )
  }

  override def bufferEncoder: Encoder[AggregationBuffer] = Encoders.kryo[AggregationBuffer]
  override def outputEncoder: Encoder[TopKCmsResult] = Encoders.product[TopKCmsResult]
}