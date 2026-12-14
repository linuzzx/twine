package dev.sasikanth.rss.reader.benchmark

import kotlin.random.Random
import kotlin.time.Instant

/**
 * About 22,500 posts over 30 days from 60 feeds: one very busy feed (400 posts a day), two busy
 * ones (60 a day) and many small ones, with every third post carrying an image and half of them
 * read. Feeds share 40 websites, so grouping by website has work to do.
 */
object SampleData {

  data class SampleFeed(
    val id: String,
    val name: String,
    val link: String,
    val homepageLink: String,
    val websiteHost: String,
  )

  data class SamplePost(
    val id: String,
    val feedId: String,
    val title: String,
    val link: String,
    val imageUrl: String?,
    val date: Long,
    val read: Boolean,
  )

  private const val FEED_COUNT = 60
  private const val DAYS = 30
  private const val HOUR = 3_600_000L
  private const val DAY = 24 * HOUR

  val feeds: List<SampleFeed> =
    List(FEED_COUNT) { index ->
      val host = "site-${index % 40}.benchmark.invalid"
      SampleFeed(
        id = "benchmark-feed-$index",
        name = "Benchmark feed $index",
        link = "https://$host/feed-$index.xml",
        homepageLink = "https://$host/",
        websiteHost = host,
      )
    }

  fun posts(now: Instant): List<SamplePost> {
    val random = Random(7)
    val nowMillis = now.toEpochMilliseconds()
    val posts = ArrayList<SamplePost>(23_000)
    var counter = 0
    for (day in 0 until DAYS) {
      feeds.forEachIndexed { index, feed ->
        val perDay =
          when {
            index == 0 -> 400
            index < 3 -> 60
            else -> random.nextInt(0, 9)
          }
        repeat(perDay) {
          val date = nowMillis - day * DAY - random.nextLong(0, DAY)
          posts +=
            SamplePost(
              id = "benchmark-post-$counter",
              feedId = feed.id,
              title = "Benchmark post $counter",
              link = "https://benchmark.invalid/${feed.id}/$counter",
              imageUrl = if (counter % 3 == 0) "https://benchmark.invalid/$counter.jpg" else null,
              date = date,
              read = random.nextBoolean(),
            )
          counter++
        }
      }
    }
    return posts
  }
}
