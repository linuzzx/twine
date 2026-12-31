/*
 * Copyright 2026 Sasikanth Miriyampalli
 *
 * Licensed under the GPL, Version 3.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.gnu.org/licenses/gpl-3.0.en.html
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */

package dev.sasikanth.rss.reader.data.repository

import androidx.paging.PagingSource
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.sasikanth.rss.reader.core.model.local.PostsSortOrder
import dev.sasikanth.rss.reader.core.model.local.ResolvedPost
import dev.sasikanth.rss.reader.data.database.ReaderDatabase
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest

class BalancedByWebsiteSortTest {

  private lateinit var driver: JdbcSqliteDriver
  private lateinit var database: ReaderDatabase
  private lateinit var postRepository: PostRepository

  @BeforeTest
  fun setup() {
    driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
    ReaderDatabase.Schema.create(driver)
    database = createTestDatabase(driver)
    postRepository = TestRepositories(driver = driver, database = database).postRepository
  }

  @AfterTest
  fun tearDown() {
    driver.close()
  }

  @Test
  fun feedsFromTheSameWebsiteShareOneSlotPerRound() = runTest {
    upsertTestFeed(id = "tazMain", name = "taz", homepageLink = "https://www.taz.de/")
    upsertTestFeed(id = "tazOeko", name = "taz Öko", homepageLink = "https://taz.de/Oeko/!p4610/")
    upsertTestFeed(id = "ytOne", name = "Channel one", homepageLink = "https://youtube.com/c/one")
    upsertTestFeed(id = "ytTwo", name = "Channel two", homepageLink = "https://youtube.com/c/two")

    insertPost(id = "taz-0", sourceId = "tazMain", postDate = localTime(day = 11, hour = 20))
    insertPost(id = "oeko-0", sourceId = "tazOeko", postDate = localTime(day = 11, hour = 19))
    insertPost(id = "taz-1", sourceId = "tazMain", postDate = localTime(day = 11, hour = 18))
    insertPost(id = "yt1-0", sourceId = "ytOne", postDate = localTime(day = 11, hour = 17))
    insertPost(id = "yt2-0", sourceId = "ytTwo", postDate = localTime(day = 11, hour = 16))

    val grouped =
      postRepository
        .allPosts(activeSourceIds = emptyList(), postsSortOrder = PostsSortOrder.BalancedByWebsite)
        .loadIds()
    assertEquals(listOf("taz-0", "yt1-0", "yt2-0", "oeko-0", "taz-1"), grouped)

    val perFeed =
      postRepository
        .allPosts(activeSourceIds = emptyList(), postsSortOrder = PostsSortOrder.Balanced)
        .loadIds()
    assertEquals(listOf("taz-0", "oeko-0", "yt1-0", "yt2-0", "taz-1"), perFeed)
    grouped.forEachIndexed { index, id ->
      val position =
        postRepository.postPosition(
          postId = id,
          activeSourceIds = emptyList(),
          postsSortOrder = PostsSortOrder.BalancedByWebsite,
        )
      assertEquals(index, position, "Position mismatch for $id")
    }

    val anchor = postRepository.postOrNull("yt2-0")!!
    val markedAbove =
      postRepository.markPostsAboveAsRead(
        postId = anchor.id,
        postSourceId = anchor.sourceId,
        postDate = anchor.postDate,
        postCreatedAt = anchor.createdAt,
        activeSourceIds = emptyList(),
        postsSortOrder = PostsSortOrder.BalancedByWebsite,
      )
    assertEquals(setOf(PostKey("taz-0", "tazMain"), PostKey("yt1-0", "ytOne")), markedAbove)
  }

  private suspend fun PagingSource<Int, ResolvedPost>.loadIds(): List<String> =
    (load(PagingSource.LoadParams.Refresh(key = null, loadSize = 50, placeholdersEnabled = false))
        as PagingSource.LoadResult.Page)
      .data
      .map { it.id }

  private fun localTime(day: Int, hour: Int): Instant =
    Instant.fromEpochMilliseconds(
      LocalDate.of(2026, 12, day)
        .atTime(hour, 0)
        .atZone(ZoneId.systemDefault())
        .toInstant()
        .toEpochMilli()
    )

  private fun upsertTestFeed(id: String, name: String, homepageLink: String) {
    database.feedQueries.upsert(
      id = id,
      name = name,
      icon = "icon",
      description = "description",
      homepageLink = homepageLink,
      createdAt = Instant.fromEpochMilliseconds(0),
      link = "https://$id.example.com/rss",
      alwaysFetchSourceArticle = false,
      showFeedFavIcon = false,
      lastUpdatedAt = Instant.fromEpochMilliseconds(0),
      enableNotifications = true,
      coverArtUrl = null,
      lastFetchAttemptAt = null,
      lastSuccessfulFetchAt = null,
    )
  }

  private fun insertPost(
    id: String,
    sourceId: String,
    postDate: Instant,
    imageUrl: String? = null,
    createdAt: Instant = Instant.fromEpochMilliseconds(0),
  ) {
    database.postQueries.upsert(
      id = id,
      sourceId = sourceId,
      title = "Title $id",
      description = "Description $id",
      imageUrl = imageUrl,
      postDate = postDate,
      createdAt = createdAt,
      updatedAt = Instant.fromEpochMilliseconds(0),
      syncedAt = Instant.fromEpochMilliseconds(0),
      link = "link-$id",
      commentsLink = null,
      audioUrl = null,
      remoteId = null,
      isDateParsedCorrectly = 1L,
      contentType = 0L,
    )
  }
}
