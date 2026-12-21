package edu.bda.project.spark

import org.apache.spark.sql.DataFrame

class EditorsDailyAggregator(wikiStream: DataFrame) extends WikiAggregator(
  wikiStream = wikiStream,
  targetCol = "user",
  windowDuration = "1 day",
  triggerInterval = "1 minute",
  collectionName = "editors_win_1d",
  eps = 0.0001,
  confidence = 0.999,
  topK = 300,
  heapCapacity = 900
)

class EditorsMinuteAggregator(wikiStream: DataFrame) extends WikiAggregator(
  wikiStream = wikiStream,
  targetCol = "user",
  windowDuration = "1 minute",
  triggerInterval = "10 seconds",
  watermark= "5 minutes",
  collectionName = "editors_win_1m",
  eps = 0.005,
  confidence = 0.99,
  topK = 100,
  heapCapacity = 300
)

class PagesDailyAggregator( wikiStream: DataFrame ) extends WikiAggregator(
  wikiStream = wikiStream,
  targetCol = "title",
  windowDuration = "1 day",
  triggerInterval = "1 minute",
  collectionName = "pages_win_1d",
  eps = 0.0001,
  confidence = 0.999,
  topK = 100,
  heapCapacity = 300
)

class PagesMinuteAggregator(wikiStream: DataFrame) extends WikiAggregator(
  wikiStream = wikiStream,
  targetCol = "title",
  windowDuration = "1 minute",
  triggerInterval = "10 seconds",
  watermark= "5 minutes",
  collectionName = "pages_win_1m",
  eps = 0.005,
  confidence = 0.99,
  topK = 50,
  heapCapacity = 100
)