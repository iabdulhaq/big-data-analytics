package edu.bda.project.kafka

import org.apache.kafka.clients.producer.{KafkaProducer, ProducerRecord}

import java.io.{BufferedReader, IOException, InputStreamReader}
import java.net.{HttpURLConnection, URI}
import java.util.Properties

object WikiKafkaProducer extends App {

  private val props = new Properties()
  props.put("bootstrap.servers", "localhost:9092")
  props.put("key.serializer", "org.apache.kafka.common.serialization.StringSerializer")
  props.put("value.serializer", "org.apache.kafka.common.serialization.StringSerializer")

  private val producer = new KafkaProducer[String, String](props)
  private val topic = "wiki-edits"

  while (true) {
    try {
      println("Connecting to Wikimedia stream...")

      val url = URI.create("https://stream.wikimedia.org/v2/stream/recentchange").toURL
      val connection = url.openConnection().asInstanceOf[HttpURLConnection]
      connection.setRequestProperty("User-Agent", "WikiEditMonitor/1.0 (s12557984@stu.najah.edu)")

      val reader = new BufferedReader(new InputStreamReader(connection.getInputStream))
      var line = reader.readLine()

      while (line != null) {
        if (line.startsWith("data: ")) {
          println(line.length)
          val jsonPayload = line.substring(6)
          val record = new ProducerRecord[String, String](topic, jsonPayload)
          producer.send(record)
        }
        line = reader.readLine()
      }
      println("null", line)

      // If the server gracefully closes the stream, line becomes null
      println("Server closed the stream. Reconnecting in 5 seconds...")
      Thread.sleep(5000)
    } catch {
      case e: IOException =>
        // If the server abruptly kills the connection, it triggers the Premature EOF here
        println(s"Connection dropped (${e.getMessage}). Reconnecting in 5 seconds...")
        Thread.sleep(5000)
    }
  }
}