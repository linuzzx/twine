package dev.sasikanth.rss.reader.benchmark

import android.content.Context
import app.cash.sqldelight.ColumnAdapter
import app.cash.sqldelight.EnumColumnAdapter
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import dev.sasikanth.rss.reader.data.database.BlockedWord
import dev.sasikanth.rss.reader.data.database.Feed
import dev.sasikanth.rss.reader.data.database.FeedGroup
import dev.sasikanth.rss.reader.data.database.Post
import dev.sasikanth.rss.reader.data.database.PostContent
import dev.sasikanth.rss.reader.data.database.ReaderDatabase
import dev.sasikanth.rss.reader.data.database.ReadingHistory
import dev.sasikanth.rss.reader.data.database.SavedSearch
import dev.sasikanth.rss.reader.data.database.User
import dev.sasikanth.rss.reader.data.database.adapter.PostFlagsAdapter
import dev.sasikanth.rss.reader.data.utils.balancedDayAnchor
import dev.sasikanth.rss.reader.data.utils.balancedDayStart
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

data class QueryTiming(val label: String, val latestMs: Double, val balancedMs: Double, val groupedMs: Double)

data class QueryBenchmarkResult(
  val sqliteVersion: String,
  val posts: Long,
  val feeds: Int,
  val timings: List<QueryTiming>,
)

/** Runs the real SQLDelight queries against a throwaway database filled with sample posts. */
class QueryBenchmark(private val context: Context) {

  fun run(progress: (String) -> Unit): QueryBenchmarkResult {
    context.deleteDatabase(DB_NAME)
    val driver =
      AndroidSqliteDriver(
        schema = ReaderDatabase.Schema,
        context = context,
        name = DB_NAME,
        factory = RequerySQLiteOpenHelperFactory(),
      )
    try {
      val database = database(driver)
      val now = Clock.System.now()

      progress("Creating test database with sample posts…")
      val posts = SampleData.posts(now)
      database.transaction {
        SampleData.feeds.forEach { feed ->
          driver.execute(
            identifier = null,
            sql =
              "INSERT INTO feed(id, name, icon, description, link, homepageLink, createdAt, websiteHost) " +
                "VALUES (?, ?, '', '', ?, ?, ?, ?)",
            parameters = 6,
          ) {
            bindString(0, feed.id)
            bindString(1, feed.name)
            bindString(2, feed.link)
            bindString(3, feed.homepageLink)
            bindLong(4, now.toEpochMilliseconds())
            bindString(5, feed.websiteHost)
          }
        }
        posts.forEach { post ->
          driver.execute(
            identifier = INSERT_POST_ID,
            sql =
              "INSERT INTO post(id, sourceId, title, description, imageUrl, postDate, createdAt, " +
                "updatedAt, syncedAt, link, flags) VALUES (?, ?, ?, '', ?, ?, ?, ?, ?, ?, ?)",
            parameters = 10,
          ) {
            bindString(0, post.id)
            bindString(1, post.feedId)
            bindString(2, post.title)
            bindString(3, post.imageUrl)
            bindLong(4, post.date)
            bindLong(5, post.date)
            bindLong(6, post.date)
            bindLong(7, post.date)
            bindString(8, post.link)
            bindLong(9, if (post.read) 2L else 0L)
          }
        }
      }
      driver.execute(null, "ANALYZE", 0)

      val sqliteVersion =
        driver
          .executeQuery(
            identifier = null,
            sql = "SELECT sqlite_version()",
            mapper = { cursor ->
              cursor.next()
              QueryResult.Value(cursor.getString(0).orEmpty())
            },
            parameters = 0,
          )
          .value

      val queries = database.postQueries
      val anchor = balancedDayAnchor()
      val dayAnchor = anchor.toEpochMilliseconds()
      val featuredDayStart = balancedDayStart(now - 24.hours, anchor)
      val past = Instant.DISTANT_PAST
      val future = Instant.DISTANT_FUTURE
      val featuredAfter = now - 24.hours
      val last24Hours = now - 24.hours
      val noIds = emptyList<String>()
      val anchorPost = posts.sortedByDescending { it.date }[300]
      val anchorDate = Instant.fromEpochMilliseconds(anchorPost.date)
      val anchorDayStart = balancedDayStart(anchorDate, anchor)

      fun nonFeatured(sort: String, offset: Long, unreadOnly: Boolean?, after: Instant): () -> Unit =
        {
          when (sort) {
            LATEST ->
              queries
                .nonFeaturedPostsLatest(
                  featuredPostsAfter = featuredAfter,
                  postsAfter = after,
                  postsUpperBound = future,
                  isSourceIdsEmpty = true,
                  sourceIds = noIds,
                  unreadOnly = unreadOnly,
                  numberOfFeaturedPosts = FEATURED,
                  limit = PAGE,
                  offset = offset,
                  sessionPostIds = noIds,
                )
                .executeAsList()
            else ->
              queries
                .nonFeaturedPostsBalanced(
                  dayAnchor = dayAnchor,
                  featuredDayStart = featuredDayStart.toEpochMilliseconds(),
                  groupFeedsByWebsite = if (sort == GROUPED) 1L else 0L,
                  featuredPostsAfter = featuredAfter,
                  postsAfter = after,
                  postsUpperBound = future,
                  isSourceIdsEmpty = true,
                  sourceIds = noIds,
                  unreadOnly = unreadOnly,
                  numberOfFeaturedPosts = FEATURED,
                  limit = PAGE,
                  offset = offset,
                  sessionPostIds = noIds,
                )
                .executeAsList()
          }
        }

      fun count(sort: String): () -> Unit = {
        when (sort) {
          LATEST ->
            queries
              .nonFeaturedPostsCount(
                featuredPostsAfter = featuredAfter,
                postsAfter = past,
                postsUpperBound = future,
                isSourceIdsEmpty = true,
                sourceIds = noIds,
                unreadOnly = null,
                numberOfFeaturedPosts = FEATURED,
                postsSortOrder = "Latest",
                sessionPostIds = noIds,
              )
              .executeAsOne()
          else ->
            queries
              .nonFeaturedPostsCountBalanced(
                dayAnchor = dayAnchor,
                featuredDayStart = featuredDayStart,
                groupFeedsByWebsite = if (sort == GROUPED) 1L else 0L,
                featuredPostsAfter = featuredAfter,
                postsAfter = past,
                postsUpperBound = future,
                isSourceIdsEmpty = true,
                sourceIds = noIds,
                unreadOnly = null,
                numberOfFeaturedPosts = FEATURED,
                sessionPostIds = noIds,
              )
              .executeAsOne()
        }
      }

      fun featured(sort: String): () -> Unit = {
        when (sort) {
          LATEST ->
            queries
              .featuredPostsLatest(
                featuredPostsAfter = featuredAfter,
                postsAfter = past,
                postsUpperBound = future,
                isSourceIdsEmpty = true,
                sourceIds = noIds,
                unreadOnly = null,
                limit = FEATURED,
                sessionPostIds = noIds,
              )
              .executeAsList()
          else ->
            queries
              .featuredPostsBalanced(
                dayAnchor = dayAnchor,
                featuredDayStart = featuredDayStart,
                groupFeedsByWebsite = if (sort == GROUPED) 1L else 0L,
                featuredPostsAfter = featuredAfter,
                postsAfter = past,
                postsUpperBound = future,
                isSourceIdsEmpty = true,
                sourceIds = noIds,
                unreadOnly = null,
                limit = FEATURED,
                sessionPostIds = noIds,
              )
              .executeAsList()
        }
      }

      fun position(sort: String): () -> Unit = {
        when (sort) {
          LATEST ->
            queries
              .postPositionLatest(
                postId = anchorPost.id,
                isSourceIdsEmpty = true,
                sourceIds = noIds,
                unreadOnly = null,
                postsAfter = past,
                postsUpperBound = future,
                postDate = anchorDate,
                postCreatedAt = anchorDate,
                sessionPostIds = noIds,
              )
              .executeAsOneOrNull()
          else ->
            queries
              .postPositionBalanced(
                dayAnchor = dayAnchor,
                anchorDayStart = anchorDayStart,
                groupFeedsByWebsite = if (sort == GROUPED) 1L else 0L,
                postId = anchorPost.id,
                postSourceId = anchorPost.feedId,
                isSourceIdsEmpty = true,
                sourceIds = noIds,
                unreadOnly = null,
                postsAfter = past,
                postsUpperBound = future,
                sessionPostIds = noIds,
              )
              .executeAsOneOrNull()
        }
      }

      val cases: List<Pair<String, (String) -> () -> Unit>> =
        listOf(
          "All, first page" to { sort -> nonFeatured(sort, 0, null, past) },
          "All, page 10" to { sort -> nonFeatured(sort, PAGE * 10, null, past) },
          "All, count" to { sort -> count(sort) },
          "Unread, first page" to { sort -> nonFeatured(sort, 0, true, past) },
          "Last 24 hours, first page" to { sort -> nonFeatured(sort, 0, null, last24Hours) },
          "Featured" to { sort -> featured(sort) },
          "Position of 300th post" to { sort -> position(sort) },
        )

      val timings =
        cases.map { (label, query) ->
          progress("Measuring: $label")
          QueryTiming(
            label = label,
            latestMs = median(query(LATEST)),
            balancedMs = median(query(BALANCED)),
            groupedMs = median(query(GROUPED)),
          )
        }

      return QueryBenchmarkResult(
        sqliteVersion = sqliteVersion,
        posts = posts.size.toLong(),
        feeds = SampleData.feeds.size,
        timings = timings,
      )
    } finally {
      driver.close()
      context.deleteDatabase(DB_NAME)
    }
  }

  private fun median(block: () -> Unit): Double {
    repeat(WARM_UP_RUNS) { block() }
    val runs =
      List(TIMED_RUNS) {
        val start = System.nanoTime()
        block()
        (System.nanoTime() - start) / 1_000_000.0
      }
    return runs.sorted()[TIMED_RUNS / 2]
  }

  private fun database(driver: AndroidSqliteDriver): ReaderDatabase {
    return ReaderDatabase(
      driver = driver,
      postAdapter =
        Post.Adapter(
          postDateAdapter = InstantAdapter,
          createdAtAdapter = InstantAdapter,
          updatedAtAdapter = InstantAdapter,
          syncedAtAdapter = InstantAdapter,
          flagsAdapter = PostFlagsAdapter,
        ),
      feedAdapter =
        Feed.Adapter(
          createdAtAdapter = InstantAdapter,
          pinnedAtAdapter = InstantAdapter,
          lastCleanUpAtAdapter = InstantAdapter,
          lastUpdatedAtAdapter = InstantAdapter,
          lastFetchAttemptAtAdapter = InstantAdapter,
          lastSuccessfulFetchAtAdapter = InstantAdapter,
        ),
      feedGroupAdapter =
        FeedGroup.Adapter(
          createdAtAdapter = InstantAdapter,
          updatedAtAdapter = InstantAdapter,
          pinnedAtAdapter = InstantAdapter,
        ),
      postContentAdapter = PostContent.Adapter(createdAtAdapter = InstantAdapter),
      blockedWordAdapter = BlockedWord.Adapter(updatedAtAdapter = InstantAdapter),
      userAdapter = User.Adapter(serviceTypeAdapter = EnumColumnAdapter()),
      readingHistoryAdapter =
        ReadingHistory.Adapter(readAtAdapter = InstantAdapter, postDateAdapter = InstantAdapter),
      savedSearchAdapter =
        SavedSearch.Adapter(
          createdAtAdapter = InstantAdapter,
          updatedAtAdapter = InstantAdapter,
          lastUsedAtAdapter = InstantAdapter,
        ),
    )
  }

  private object InstantAdapter : ColumnAdapter<Instant, Long> {
    override fun decode(databaseValue: Long): Instant = Instant.fromEpochMilliseconds(databaseValue)

    override fun encode(value: Instant): Long = value.toEpochMilliseconds()
  }

  private companion object {
    const val DB_NAME = "balanced-benchmark.db"
    const val INSERT_POST_ID = 9_100_001
    const val PAGE = 20L
    const val FEATURED = 6L
    const val WARM_UP_RUNS = 3
    const val TIMED_RUNS = 15
    const val LATEST = "latest"
    const val BALANCED = "balanced"
    const val GROUPED = "grouped"
  }
}
