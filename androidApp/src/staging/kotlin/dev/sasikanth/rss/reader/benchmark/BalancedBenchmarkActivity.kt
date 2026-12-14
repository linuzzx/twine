package dev.sasikanth.rss.reader.benchmark

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BalancedBenchmarkActivity : ComponentActivity() {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private lateinit var status: TextView
  private lateinit var output: TextView
  private lateinit var runButton: Button
  private lateinit var shareButton: Button
  private var report: String = ""

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    val padding = (20 * resources.displayMetrics.density).toInt()
    val content =
      LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(padding, padding, padding, padding)
      }
    content.addView(
      TextView(this).apply {
        text = "Balanced feed benchmark"
        textSize = 22f
        setTypeface(typeface, Typeface.BOLD)
      }
    )
    content.addView(
      TextView(this).apply {
        text =
          "Measures the Latest and Balanced queries on a test database with about 22,500 posts, " +
            "then opens Home and scrolls it automatically with both sort orders while recording " +
            "frame times.\n\nKeep the phone unlocked and don't touch the screen while it runs " +
            "(about 3 minutes). The sample posts are removed and your sort settings are restored " +
            "afterwards."
        setPadding(0, padding / 2, 0, padding / 2)
      }
    )
    runButton = Button(this).apply {
      text = "Run benchmark"
      setOnClickListener { runBenchmark() }
    }
    shareButton = Button(this).apply {
      text = "Share results"
      isEnabled = false
      setOnClickListener { shareReport() }
    }
    status = TextView(this).apply { setPadding(0, padding / 2, 0, padding / 2) }
    output = TextView(this).apply {
      typeface = Typeface.MONOSPACE
      textSize = 12f
      setTextIsSelectable(true)
    }
    content.addView(runButton)
    content.addView(shareButton)
    content.addView(status)
    content.addView(output)

    val root = ScrollView(this).apply { addView(content) }
    ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
      val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
      view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
      insets
    }
    setContentView(root)
  }

  override fun onDestroy() {
    scope.cancel()
    super.onDestroy()
  }

  private fun runBenchmark() {
    runButton.isEnabled = false
    shareButton.isEnabled = false
    output.text = ""
    scope.launch {
      try {
        val queries =
          withContext(Dispatchers.IO) {
            QueryBenchmark(applicationContext).run { message -> showStatus(message) }
          }
        output.text = buildReport(queries, scroll = null)

        val scroll = ScrollBenchmark(this@BalancedBenchmarkActivity).run { showStatus(it) }
        report = buildReport(queries, scroll)
        output.text = report
        status.text = "Done. Tap “Share results” to send them."
        shareButton.isEnabled = true
      } catch (e: Throwable) {
        status.text = "Benchmark failed: ${e.message ?: e::class.simpleName}"
        report = output.text.toString() + "\n\nError: ${e.stackTraceToString().take(2000)}"
        shareButton.isEnabled = true
      } finally {
        runButton.isEnabled = true
      }
    }
  }

  private fun showStatus(message: String) {
    runOnUiThread { status.text = message }
  }

  private fun shareReport() {
    val clipboard = getSystemService(ClipboardManager::class.java)
    clipboard.setPrimaryClip(ClipData.newPlainText("Balanced benchmark", report))
    Toast.makeText(this, "Copied to clipboard", Toast.LENGTH_SHORT).show()
    val send =
      Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, report)
      }
    startActivity(Intent.createChooser(send, "Share results"))
  }

  private fun buildReport(queries: QueryBenchmarkResult, scroll: List<ScrollStats>?): String {
    fun ms(value: Double) = String.format(Locale.US, "%.1f ms", value)
    val appVersion =
      runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"

    return buildString {
      appendLine("**On-device benchmark** (staging build $appVersion)")
      appendLine()
      appendLine(
        "- Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} " +
          "(SDK ${Build.VERSION.SDK_INT})"
      )
      appendLine("- SQLite ${queries.sqliteVersion}")
      appendLine(
        "- Test database: ${String.format(Locale.US, "%,d", queries.posts)} posts from " +
          "${queries.feeds} feeds over 30 days"
      )
      appendLine()
      appendLine("Query times (median of 15 runs):")
      appendLine()
      appendLine("| Query | Latest | Balanced | Balanced, grouped by website |")
      appendLine("| --- | --- | --- | --- |")
      queries.timings.forEach {
        appendLine("| ${it.label} | ${ms(it.latestMs)} | ${ms(it.balancedMs)} | ${ms(it.groupedMs)} |")
      }
      if (scroll != null) {
        appendLine()
        appendLine("Scrolling Home automatically (16 flings through the same sample posts):")
        appendLine()
        appendLine("| | ${scroll.joinToString(" | ") { it.label }} |")
        appendLine("| --- |${scroll.joinToString("") { " --- |" }}")
        appendLine("| Frames | ${scroll.joinToString(" | ") { it.frames.toString() }} |")
        appendLine(
          "| Janky frames | ${scroll.joinToString(" | ") { String.format(Locale.US, "%.1f%%", it.jankyPercent) }} |"
        )
        appendLine("| 50th percentile | ${scroll.joinToString(" | ") { ms(it.p50Ms) }} |")
        appendLine("| 90th percentile | ${scroll.joinToString(" | ") { ms(it.p90Ms) }} |")
        appendLine("| 99th percentile | ${scroll.joinToString(" | ") { ms(it.p99Ms) }} |")
      }
    }
  }
}
