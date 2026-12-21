package edu.bda.project.spark

import org.apache.spark.sql.functions.{col, to_timestamp, trim, udaf, window}
import org.apache.spark.sql.streaming.{StreamingQuery, Trigger}
import org.apache.spark.sql.{DataFrame, Encoders}

class WikiAggregator(
                      protected val wikiStream: DataFrame,
                      protected val targetCol: String,
                      protected val windowDuration: String,
                      protected val triggerInterval: String,
                      protected val collectionName: String,
                      protected val eps: Double,
                      protected val confidence: Double = 0.999,
                      protected val topK: Int,
                      protected val heapCapacity: Int,
                      protected val seed: Int = 42,
                      protected val watermark: String = "30 minutes",
                      protected val database: String = "wiki_stream_monitor_v4"
                    ) {

  def start(): StreamingQuery = {
    val timedStream = wikiStream
      .filter(col(targetCol).isNotNull && trim(col(targetCol)) =!= "")
      .withColumn("event_time", to_timestamp(col("timestamp")))

    val cmsTopK = udaf(
      new TopKCmsAggregator(eps, confidence, seed, topK, heapCapacity),
      Encoders.STRING
    )

    val cmsDF = timedStream
      .withWatermark("event_time", watermark)
      .groupBy(window(col("event_time"), windowDuration))
      .agg(cmsTopK(col(targetCol)).as("res"))
      .select(
        col("window.start").as("window_start"),
        col("res.total_edits").as("total_edits"),
        col("res.cms_binary").as("cms_binary"),
        col("res.candidates").as("candidates")
      )

    cmsDF.writeStream
      .option("queryname", collectionName)
      .option("checkpointlocation", s"./checkpoints/$collectionName")
      .trigger(Trigger.ProcessingTime(triggerInterval))
      .outputMode("update")
      .foreachBatch { (batchDF: DataFrame, _: Long) =>
        if (!batchDF.isEmpty) {
          batchDF
            .coalesce(1)
            .write
            .format("mongodb")
            .mode("append")
            .option("database", database)
            .option("collection", collectionName)
            .option("operationtype", "replace")
            .option("idfieldlist", "window_start")
            .save()
        }
      }
      .start()
  }
}