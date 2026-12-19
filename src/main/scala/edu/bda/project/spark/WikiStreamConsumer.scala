package edu.bda.project.spark

import org.apache.spark.sql.{SparkSession}

object WikiStreamConsumer extends App{

    val spark = SparkSession.builder
      .appName("Wiki_Stream_Monitor")
      .master("local[4]")
      .config("spark.driver.memory", "4g")
      .config("spark.sql.shuffle.partitions", "8") // Down from default 200
      .config("spark.mongodb.write.connection.uri", "mongodb://localhost:27017")
      .getOrCreate()

    spark.sparkContext.setLogLevel("WARN")

    private val wikiStream = new WikiStream(spark).getStream()

    //will be used for testing
    new WikiBackup(wikiStream).start()

    new EditorsMinuteAggregator(wikiStream).start()
    new EditorsDailyAggregator(wikiStream).start()

    new PagesMinuteAggregator(wikiStream).start()
    new PagesDailyAggregator(wikiStream).start()

    // Keeps the driver alive until either query fails or is stopped
    spark.streams.awaitAnyTermination()
}