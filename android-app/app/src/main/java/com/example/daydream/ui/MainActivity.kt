package com.example.daydream.ui

import android.app.WallpaperManager
import android.content.Context
import android.content.SharedPreferences
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.io.InputStream
import java.util.Calendar

// ---------------------------------------------------------------------
// Data classes -- what we read out of story_package.json.
// ---------------------------------------------------------------------
data class Chapter(
    val day: Int,
    val title: String,
    val beat: String,
    val imageFile: String
)

data class StoryPackage(
    val title: String,
    val totalDays: Int,
    val chapters: List<Chapter>
)

// ---------------------------------------------------------------------
// Phase 6 -- date-gating logic (unchanged).
// ---------------------------------------------------------------------

private const val PREFS_NAME = "daydream_prefs"
private const val KEY_START_DATE_MILLIS = "story_start_date_millis"
private const val KEY_LAST_WALLPAPER_DAY = "last_wallpaper_day"
private const val LOG_TAG = "DayDream"

private fun todayMidnightMillis(): Long {
    val cal = Calendar.getInstance()
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

private fun getOrCreateStartDate(prefs: SharedPreferences): Long {
    val existing = prefs.getLong(KEY_START_DATE_MILLIS, -1L)
    if (existing != -1L) return existing

    val newStart = todayMidnightMillis()
    prefs.edit().putLong(KEY_START_DATE_MILLIS, newStart).apply()
    return newStart
}

private fun computeCurrentDay(startDateMillis: Long, totalDays: Int): Int {
    val msPerDay = 24L * 60L * 60L * 1000L
    val daysSinceStart = ((todayMidnightMillis() - startDateMillis) / msPerDay).toInt() + 1
    return daysSinceStart.coerceIn(1, totalDays)
}

// ---------------------------------------------------------------------
// Phase 7 -- lock screen wallpaper (lock screen only, never home screen).
//
// Returns null on success, or an error message on failure, so the UI can
// show exactly what went wrong instead of a generic failure.
// ---------------------------------------------------------------------
private fun setLockScreenWallpaper(context: Context, bitmap: android.graphics.Bitmap): String? {
    return try {
        val wallpaperManager = WallpaperManager.getInstance(context)
        wallpaperManager.setBitmap(
            bitmap,
            null,   // visibleCropHint: null = use the whole bitmap
            true,   // allowBackup
            WallpaperManager.FLAG_LOCK
        )
        null
    } catch (e: Exception) {
        Log.e(LOG_TAG, "Setting lock screen wallpaper failed", e)
        e.message ?: e.javaClass.simpleName
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val story = loadStoryPackage()

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val startDateMillis = getOrCreateStartDate(prefs)
        val currentDay = computeCurrentDay(startDateMillis, story.totalDays)
        val isStoryComplete = currentDay >= story.totalDays &&
                computeCurrentDay(startDateMillis, Int.MAX_VALUE) > story.totalDays

        val chapter = story.chapters.first { it.day == currentDay }
        val bitmap = loadImageFromAssets(chapter.imageFile)

        // Automatic: set the lock screen once per unlocked day.
        val lastWallpaperDay = prefs.getInt(KEY_LAST_WALLPAPER_DAY, -1)
        val initialStatus: String
        if (lastWallpaperDay != currentDay) {
            val error = setLockScreenWallpaper(this, bitmap)
            if (error == null) {
                prefs.edit().putInt(KEY_LAST_WALLPAPER_DAY, currentDay).apply()
                initialStatus = "Lock screen updated for Day $currentDay."
            } else {
                initialStatus = "Couldn't set lock screen: $error"
            }
        } else {
            initialStatus = "Lock screen was already set for Day $currentDay today."
        }

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    var status by remember { mutableStateOf(initialStatus) }

                    ChapterScreen(
                        storyTitle = story.title,
                        chapter = chapter,
                        totalDays = story.totalDays,
                        isStoryComplete = isStoryComplete,
                        bitmap = bitmap,
                        statusMessage = status,
                        onSetLockScreenClick = {
                            val error = setLockScreenWallpaper(this@MainActivity, bitmap)
                            status = if (error == null) {
                                prefs.edit().putInt(KEY_LAST_WALLPAPER_DAY, currentDay).apply()
                                "Lock screen set for Day $currentDay. Lock the phone to check."
                            } else {
                                "Couldn't set lock screen: $error"
                            }
                        }
                    )
                }
            }
        }
    }

    private fun loadStoryPackage(): StoryPackage {
        val jsonText = assets.open("story_package/story_package.json")
            .bufferedReader()
            .use { it.readText() }

        val root = JSONObject(jsonText)
        val chaptersArray = root.getJSONArray("chapters")

        val chapters = mutableListOf<Chapter>()
        for (i in 0 until chaptersArray.length()) {
            val c = chaptersArray.getJSONObject(i)
            chapters.add(
                Chapter(
                    day = c.getInt("day"),
                    title = c.getString("title"),
                    beat = c.getString("beat"),
                    imageFile = c.getString("image_file")
                )
            )
        }

        return StoryPackage(
            title = root.getString("title"),
            totalDays = root.getInt("total_days"),
            chapters = chapters
        )
    }

    private fun loadImageFromAssets(filename: String): android.graphics.Bitmap {
        val stream: InputStream = assets.open("story_package/images/$filename")
        return BitmapFactory.decodeStream(stream)
    }
}

@Composable
fun ChapterScreen(
    storyTitle: String,
    chapter: Chapter,
    totalDays: Int,
    isStoryComplete: Boolean,
    bitmap: android.graphics.Bitmap,
    statusMessage: String,
    onSetLockScreenClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = storyTitle,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = "Day ${chapter.day} of $totalDays",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = chapter.title,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(modifier = Modifier.height(12.dp))

        Button(onClick = onSetLockScreenClick) {
            Text("Set as lock screen")
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = statusMessage,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp)
        )

        Spacer(modifier = Modifier.height(16.dp))

        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = chapter.title,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
        )

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = chapter.beat,
            fontSize = 16.sp,
            modifier = Modifier.padding(horizontal = 8.dp)
        )

        if (isStoryComplete) {
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "The story is complete.",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Spacer(modifier = Modifier.height(32.dp))
    }
}
