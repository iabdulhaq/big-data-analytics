scalaVersion := "2.13.18"

lazy val root = rootProject
  .settings(
    name := "big-data-analytics",
    version := "0.1",
    libraryDependencies ++= Seq(
      //You can add library dependencies here, for example,
      "org.apache.spark" %% "spark-core" % "4.2.0",
      "org.apache.spark" %% "spark-sql" % "4.2.0",
      // Core Kafka clients (Producer)
      "org.apache.kafka" % "kafka-clients" % "3.7.0",

      // Spark Structured Streaming integration for Kafka (Consumer)
      "org.apache.spark" %% "spark-sql-kafka-0-10" % "4.2.0",

      //mongoDb
      "org.mongodb.spark" %% "mongo-spark-connector" % "11.2.0"
    ),
    // Run in a separate JVM so Spark gets the Java module options it needs
    fork := true,
    // --add-opens=java.base/java.lang=ALL-UNNAMED --add-opens=java.base/java.lang.invoke=ALL-UNNAMED --add-opens=java.base/java.nio=ALL-UNNAMED --add-opens=java.base/java.net=ALL-UNNAMED --add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/sun.nio.ch=ALL-UNNAMED
    javaOptions ++= Seq(
      "--add-opens=java.base/java.lang=ALL-UNNAMED",
      "--add-opens=java.base/java.lang.invoke=ALL-UNNAMED",
      "--add-opens=java.base/java.nio=ALL-UNNAMED",
      "--add-opens=java.base/java.net=ALL-UNNAMED",
      "--add-opens=java.base/java.util=ALL-UNNAMED",
      "--add-opens=java.base/sun.nio.ch=ALL-UNNAMED"
    )
  )
