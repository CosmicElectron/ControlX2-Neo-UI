package com.jwoglom.controlx2.presentation.util

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import com.jwoglom.controlx2.shared.util.LogSecrets
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class SupportBundleSummary(
    val debugFileCount: Int,
    val totalLogLines: Long,
    val rangeStart: String,
    val rangeEnd: String
)

fun formatLogLineCount(totalLogLines: Long): String {
    return String.format(Locale.US, "%,d", totalLogLines)
}

private val bundleTimestampFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)

private fun formatBundleFilenameTimestamp(timestamp: Instant): String {
    return bundleTimestampFormatter.format(timestamp)
}

private fun listDebugLogFiles(context: Context): List<File> {
    return context.filesDir.listFiles { file ->
        file.isFile && file.name.startsWith("debugLog-") && file.name.endsWith(".txt")
    }?.sortedBy { it.name }.orEmpty()
}

private data class SupportBundleData(
    val summary: SupportBundleSummary,
    val debugLogs: List<File>
)

private fun countFileLines(file: File): Long {
    return file.bufferedReader().useLines { lines -> lines.count().toLong() }
}

private fun getSupportBundleData(context: Context): SupportBundleData? {
    val debugLogs = listDebugLogFiles(context)
    if (debugLogs.isEmpty()) {
        return null
    }

    val totalLogLines = debugLogs.sumOf { countFileLines(it) }
    val minModified = debugLogs.minOf { it.lastModified() }
    val maxModified = debugLogs.maxOf { it.lastModified() }
    val summary = SupportBundleSummary(
        debugFileCount = debugLogs.size,
        totalLogLines = totalLogLines,
        rangeStart = Instant.ofEpochMilli(minModified).toString(),
        rangeEnd = Instant.ofEpochMilli(maxModified).toString()
    )
    return SupportBundleData(summary, debugLogs)
}

fun getSupportBundleSummary(context: Context): SupportBundleSummary? {
    return getSupportBundleData(context)?.summary
}

private const val BUNDLE_NAME = "controlx2-support-bundle-"

/** The logs as they leave the phone: without the pump's keys, which files from older versions of the app still hold. */
internal fun createSupportBundleZip(context: Context, timestamp: String, debugLogs: List<File> = listDebugLogFiles(context)): File {
    // An earlier bundle has done its work, and may be from a version that left the keys in.
    context.filesDir.listFiles { f -> f.name.startsWith(BUNDLE_NAME) }?.forEach { it.delete() }
    val bundleFile = File(context.filesDir, "$BUNDLE_NAME$timestamp.zip")
    ZipOutputStream(FileOutputStream(bundleFile, false)).use { zipOutputStream ->
        debugLogs.forEach { logFile ->
            zipOutputStream.putNextEntry(ZipEntry(logFile.name))
            val out = zipOutputStream.bufferedWriter()
            logFile.useLines { lines ->
                lines.forEach { out.append(LogSecrets.hide(it)).append('\n') }
            }
            out.flush()
            zipOutputStream.closeEntry()
        }
    }
    return bundleFile
}

/** Packing goes through every line, so it is not done on the main thread. */
suspend fun shareSupportBundle(context: Context) {
    val now = Instant.now()
    val bundleFile = withContext(Dispatchers.IO) {
        if (listDebugLogFiles(context).isEmpty()) null else createSupportBundleZip(context, formatBundleFilenameTimestamp(now))
    }
    if (bundleFile == null) {
        Toast.makeText(context, "No debug logs are available to share.", Toast.LENGTH_SHORT).show()
        return
    }
    val uri = FileProvider.getUriForFile(context, context.packageName, bundleFile)
    val intent = Intent(Intent.ACTION_SEND)
        .setType("application/zip")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_SUBJECT, "ControlX2 debug logs, $now")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    context.startActivity(Intent.createChooser(intent, "Share the debug logs"))
}
