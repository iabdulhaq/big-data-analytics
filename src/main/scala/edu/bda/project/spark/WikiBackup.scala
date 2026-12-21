package edu.bda.project.spark

import org.apache.spark.sql.functions.{col, current_timestamp, trim}
import org.apache.spark.sql.streaming.{StreamingQuery, Trigger}
import org.apache.spark.sql.DataFrame

class WikiBackup(wikiStream: DataFrame) {
  def start(): StreamingQuery = {
    wikiStream
      .filter(col("user").isNotNull && trim(col("user")) =!= "")
      .withColumn("ingested_at", current_timestamp())
      .writeStream
      .option("queryname", "wiki_raw_backup")
      .option("checkpointlocation", "./checkpoints/wiki_raw_backup")
      .trigger(Trigger.ProcessingTime("10 seconds"))
      .format("mongodb")
      .outputMode("append")
      .option("database", "wiki_stream_bkup_v4")
      .option("collection", "messages")
      .start()
  }
}