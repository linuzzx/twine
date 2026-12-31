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

package dev.sasikanth.rss.reader.data.utils

import dev.sasikanth.rss.reader.core.model.local.PostsSortOrder
import dev.sasikanth.rss.reader.data.database.PostQueries

internal val PostsSortOrder.isBalanced: Boolean
  get() = this == PostsSortOrder.Balanced || this == PostsSortOrder.BalancedByWebsite

/** The `websiteGroups` argument of the balanced queries. Empty when feeds aren't grouped. */
internal fun PostQueries.websiteGroups(sortOrder: PostsSortOrder): String =
  if (sortOrder == PostsSortOrder.BalancedByWebsite) {
    websiteGroupsOf(feedHomepageLinks { id, homepageLink -> id to homepageLink }.executeAsList())
  } else {
    ""
  }

/**
 * Encodes which feeds share a website as `|feedId|groupKey|feedId|groupKey|`, with group keys of
 * exactly [GROUP_KEY_LENGTH] characters so the queries can cut them out. Feeds that are alone on
 * their website are left out and count as their own source.
 */
internal fun websiteGroupsOf(homepageLinksByFeedId: List<Pair<String, String>>): String {
  val sharedWebsites =
    homepageLinksByFeedId
      .mapNotNull { (id, homepageLink) -> websiteHostOf(homepageLink)?.let { host -> host to id } }
      .groupBy({ it.first }, { it.second })
      .values
      .filter { feedIds -> feedIds.size > 1 }
  if (sharedWebsites.isEmpty()) return ""

  return sharedWebsites
    .flatMapIndexed { index, feedIds ->
      val groupKey = index.toString().padStart(GROUP_KEY_LENGTH, '0')
      feedIds.map { feedId -> "$feedId|$groupKey" }
    }
    .joinToString(separator = "|", prefix = "|", postfix = "|")
}

/**
 * Normalized host of a feed's homepage. Returns null when the homepage points at a single creator
 * on a shared platform (profiles, channels, communities), so those feeds are never merged.
 */
internal fun websiteHostOf(homepageLink: String): String? {
  val link = homepageLink.trim().lowercase()
  val rest = link.substringAfter("://", link)
  val authority = rest.takeWhile { it != '/' && it != '?' && it != '#' }
  val path = rest.drop(authority.length).takeWhile { it != '?' && it != '#' }
  val host = authority.substringAfterLast('@').substringBefore(':').removePrefix("www.")

  return host.takeUnless { it.isEmpty() || creatorPathPrefixes.any(path::startsWith) }
}

private const val GROUP_KEY_LENGTH = 8

private val creatorPathPrefixes =
  listOf("/@", "/~", "/u/", "/user/", "/users/", "/c/", "/channel/", "/r/", "/profile/")
