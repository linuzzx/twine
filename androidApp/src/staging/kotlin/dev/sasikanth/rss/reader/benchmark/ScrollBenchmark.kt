package dev.sasikanth.rss.reader.benchmark

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.MotionEvent
import android.view.View
import android.view.Window
import dev.sasikanth.rss.reader.MainActivity
import dev.sasikanth.rss.reader.ReaderApplication
import dev.sasikanth.rss.reader.core.model.local.PostsSortOrder
import dev.sasikanth.rss.reader.core.model.local.PostsType
import dev.sasikanth.rss.reader.core.model.remote.FeedPayload
import dev.sasikanth.rss.reader.core.model.remote.PostPayload
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout

data class ScrollStats(
  val label: String,
  val frames: Int,
  val jankyPercent: Double,
  val p50Ms: Double,
  val p90Ms: Double,
  val p99Ms: Double,
)

/**
 * Fills the app with sample posts, opens Home, and flings through the list with Latest and with
 * Balanced while recording frame times. Settings are restored and the sample feeds removed after.
 */
class ScrollBenchmark(private val activity: Activity) {

  private val application = activity.application as ReaderApplication
  private val rssRepository = application.appComponent.rssRepository
  private val settingsRepository = application.appComponent.settingsRepository

  suspend fun run(progress: (String) -> Unit): List<ScrollStats> {
    val originalSortOrder = settingsRepository.postsSortOrder.first()
    val originalPostsType = settingsRepository.postsType.first()

    try {
      progress("Adding sample posts to the app (this takes a moment)…")
      seed()

      val results = mutableListOf<ScrollStats>()
      for ((label, sortOrder) in
        listOf("Latest" to PostsSortOrder.Latest, "Balanced" to PostsSortOrder.Balanced)) {
        progress("Scrolling Home with $label…")
        settingsRepository.updatePostsType(PostsType.ALL)
        settingsRepository.updatePostsSortOrder(sortOrder)
        results += scrollHome(label)
      }
      return results
    } finally {
      progress("Cleaning up…")
      settingsRepository.updatePostsSortOrder(originalSortOrder)
      settingsRepository.updatePostsType(originalPostsType)
      SampleData.feeds.forEach { rssRepository.removeFeed(it.id) }
      activity.startActivity(
        Intent(activity, activity::class.java)
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
      )
    }
  }

  private suspend fun seed() {
    val posts = SampleData.posts(Clock.System.now()).groupBy { it.feedId }
    SampleData.feeds.forEach { feed ->
      val payload =
        FeedPayload(
          name = feed.name,
          icon = "",
          description = "",
          homepageLink = feed.homepageLink,
          link = feed.link,
          posts =
            posts[feed.id]
              .orEmpty()
              .map { post ->
                PostPayload(
                  title = post.title,
                  link = post.link,
                  description = "Sample post for the balanced feed benchmark.",
                  rawContent = null,
                  fullContent = null,
                  imageUrl = null,
                  date = post.date,
                  commentsLink = null,
                  isDateParsedCorrectly = true,
                )
              }
              .asFlow(),
        )
      rssRepository.upsertFeedWithPosts(
        feedPayload = payload,
        feedId = feed.id,
        enableNotifications = false,
        updateWidgets = false,
      )
      rssRepository.updateFeedPaused(feed.id, true)
    }
  }

  private suspend fun scrollHome(label: String): ScrollStats {
    val home = CompletableDeferred<Activity>()
    val callbacks =
      object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) {
          if (activity is MainActivity) home.complete(activity)
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

        override fun onActivityStarted(activity: Activity) = Unit

        override fun onActivityPaused(activity: Activity) = Unit

        override fun onActivityStopped(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        override fun onActivityDestroyed(activity: Activity) = Unit
      }
    application.registerActivityLifecycleCallbacks(callbacks)
    try {
      activity.startActivity(
        Intent(activity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      )
      val homeActivity = withTimeout(15_000) { home.await() }
      delay(SETTLE_MS)

      val view = homeActivity.window.decorView
      val recorder = FrameRecorder(homeActivity.window, homeActivity)
      recorder.start()
      repeat(FLINGS) { index ->
        fling(view, towardsEnd = index < FLINGS - 4)
        delay(PAUSE_BETWEEN_FLINGS_MS)
      }
      delay(SETTLE_MS)
      return recorder.stop(label)
    } finally {
      application.unregisterActivityLifecycleCallbacks(callbacks)
    }
  }

  private suspend fun fling(view: View, towardsEnd: Boolean) {
    val x = view.width / 2f
    val startY = view.height * if (towardsEnd) 0.7f else 0.35f
    val endY = view.height * if (towardsEnd) 0.35f else 0.7f
    val downTime = SystemClock.uptimeMillis()
    dispatch(view, MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, startY, 0))
    for (step in 1..FLING_STEPS) {
      delay(FLING_STEP_MS)
      val y = startY + (endY - startY) * step / FLING_STEPS
      val now = SystemClock.uptimeMillis()
      dispatch(view, MotionEvent.obtain(downTime, now, MotionEvent.ACTION_MOVE, x, y, 0))
    }
    val now = SystemClock.uptimeMillis()
    dispatch(view, MotionEvent.obtain(downTime, now, MotionEvent.ACTION_UP, x, endY, 0))
  }

  private fun dispatch(view: View, event: MotionEvent) {
    view.dispatchTouchEvent(event)
    event.recycle()
  }

  private class FrameRecorder(private val window: Window, activity: Activity) {
    private val durationsMs = CopyOnWriteArrayList<Double>()
    private val janky = java.util.concurrent.atomic.AtomicInteger()
    private val thread = HandlerThread("benchmark-frames").apply { start() }
    @Suppress("DEPRECATION")
    private val fallbackDeadlineNanos =
      (1_000_000_000.0 / activity.windowManager.defaultDisplay.refreshRate).toLong()

    private val listener =
      Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return@OnFrameMetricsAvailableListener
        val total = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
        val deadline =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            metrics.getMetric(FrameMetrics.DEADLINE)
          } else {
            fallbackDeadlineNanos
          }
        durationsMs += total / 1_000_000.0
        if (total > deadline) janky.incrementAndGet()
      }

    fun start() {
      window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper))
    }

    fun stop(label: String): ScrollStats {
      window.removeOnFrameMetricsAvailableListener(listener)
      thread.quitSafely()
      val sorted = durationsMs.sorted()
      fun percentile(p: Double): Double =
        if (sorted.isEmpty()) 0.0 else sorted[((sorted.size - 1) * p).roundToInt()]
      return ScrollStats(
        label = label,
        frames = sorted.size,
        jankyPercent = if (sorted.isEmpty()) 0.0 else janky.get() * 100.0 / sorted.size,
        p50Ms = percentile(0.5),
        p90Ms = percentile(0.9),
        p99Ms = percentile(0.99),
      )
    }
  }

  private companion object {
    const val SETTLE_MS = 3_000L
    const val FLINGS = 16
    const val FLING_STEPS = 8
    const val FLING_STEP_MS = 12L
    const val PAUSE_BETWEEN_FLINGS_MS = 700L
  }
}
