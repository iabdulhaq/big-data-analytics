package edu.bda.project.spark

import org.apache.spark.sql.functions.{col, from_json}
import org.apache.spark.sql.types.{BooleanType, LongType, StringType, StructType}
import org.apache.spark.sql.{DataFrame, SparkSession}

class WikiStream(spark: SparkSession){
  private val wikiSchema = new StructType()
    .add("title", StringType) //in use
    .add("user", StringType)  //in use
    .add("type", StringType) //in use
    .add("bot", BooleanType) //in use
    .add("timestamp", LongType)  //in use

  def getStream(): DataFrame = {
    // Connect to Kafka
    val rawKafkaStream = spark.readStream
      .format("kafka")
      .option("kafka.bootstrap.servers", "localhost:9092")
      .option("subscribe", "wiki-edits")
      // How many times and how far apart Spark retries fetching partition offsets before failing a micro-batch (Spark defaults are typically 3 retries / 10 ms).
      // Give Spark real spacing between offset-fetch retries (default is 3 retries / 10ms)
      // Optional, but useful. Gives ~6 seconds of grace if Docker pauses, your laptop briefly stalls, or you restart the broker.
      .option("fetchOffset.numRetries", "6")
      .option("fetchOffset.retryIntervalMs", "1000")
      // Only read new messages unless checkouts points already recorded
      .option("startingOffsets", "latest")
      .option("maxOffsetsPerTrigger", 50000)
      .load()

    rawKafkaStream
      // Kafka stores data as binary bytes, cast it to String
      .selectExpr("CAST(value AS STRING) as json_string")
      // Apply the schema to the JSON string
      .select(from_json(col("json_string"), wikiSchema).as("data"))
      // Flatten the struct into top-level columns
      .select("data.*")
      // Filter out bots and keep only actual edits
      .filter(col("bot") === false && col("type").isin("edit", "new"))
  }
}