package com.example.daydream.ui

import android.app.WallpaperManager
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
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
    val ending: String,
    val characterNames: List<String>,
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
// Returns null on success, or an error message on failure.
// ---------------------------------------------------------------------
private fun setLockScreenWallpaper(context: Context, bitmap: Bitmap): String? {
    return try {
        val wallpaperManager = WallpaperManager.getInstance(context)
        wallpaperManager.setBitmap(bitmap, null, true, WallpaperManager.FLAG_LOCK)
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

        // Debug controls only appear in debug builds (the ones Android Studio installs).
        val isDebug = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val msPerDay = 24L * 60L * 60L * 1000L

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    var startMillis by remember { mutableStateOf(getOrCreateStartDate(prefs)) }

                    val currentDay = computeCurrentDay(startMillis, story.totalDays)
                    val isStoryComplete = currentDay >= story.totalDays &&
                            computeCurrentDay(startMillis, Int.MAX_VALUE) > story.totalDays
                    val chapter = story.chapters.first { it.day == currentDay }
                    val bitmap = remember(currentDay) { loadImageFromAssets(chapter.imageFile) }

                    var status by remember { mutableStateOf("") }

                    // Automatic: set the lock screen once per unlocked day.
                    LaunchedEffect(currentDay) {
                        val last = prefs.getInt(KEY_LAST_WALLPAPER_DAY, -1)
                        if (last != currentDay) {
                            val error = setLockScreenWallpaper(this@MainActivity, bitmap)
                            if (error == null) {
                                prefs.edit().putInt(KEY_LAST_WALLPAPER_DAY, currentDay).apply()
                                status = "Lock screen updated for Day $currentDay."
                            } else {
                                status = "Couldn't set lock screen: $error"
                            }
                        } else {
                            status = "Lock screen was already set for Day $currentDay today."
                        }
                    }

                    // Debug day shown on the controls: 1..total, or total+1 meaning "complete".
                    val debugDay = if (isStoryComplete) story.totalDays + 1 else currentDay
                    val jumpToDay = { target: Int ->
                        val day = target.coerceIn(1, story.totalDays + 1)
                        startMillis = todayMidnightMillis() - (day - 1) * msPerDay
                        prefs.edit().putLong(KEY_START_DATE_MILLIS, startMillis).apply()
                    }

                    // Phase 8 navigation: simple state, no extra dependencies.
                    var showGallery by remember { mutableStateOf(false) }
                    var readerDay by remember { mutableStateOf<Int?>(null) }

                    // System back: reader -> gallery -> today.
                    BackHandler(enabled = showGallery || readerDay != null) {
                        if (readerDay != null) readerDay = null else showGallery = false
                    }

                    val openDay = readerDay
                    when {
                        openDay != null -> {
                            val ch = story.chapters.first { it.day == openDay }
                            ReaderScreen(
                                chapter = ch,
                                totalDays = story.totalDays,
                                bitmap = remember(openDay) { loadImageFromAssets(ch.imageFile) },
                                onBack = { readerDay = null }
                            )
                        }

                        showGallery -> GalleryScreen(
                            story = story,
                            currentDay = currentDay,
                            isStoryComplete = isStoryComplete,
                            loadThumbnail = { file -> loadImageFromAssets(file, sampleSize = 4) },
                            onOpenChapter = { readerDay = it },
                            onBack = { showGallery = false }
                        )

                        else -> ChapterScreen(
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
                            },
                            onOpenGallery = { showGallery = true },
                            isDebug = isDebug,
                            debugDay = debugDay,
                            onDebugJump = jumpToDay
                        )
                    }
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

        // Characters may be objects with a "name" or plain strings; handle both.
        val names = mutableListOf<String>()
        val charArray = root.optJSONArray("characters")
        if (charArray != null) {
            for (i in 0 until charArray.length()) {
                val item = charArray.opt(i)
                val name = if (item is JSONObject) item.optString("name") else item.toString()
                if (name.isNotBlank()) names.add(name)
            }
        }

        return StoryPackage(
            title = root.getString("title"),
            totalDays = root.getInt("total_days"),
            ending = root.optString("ending", ""),
            characterNames = names,
            chapters = chapters
        )
    }

    // sampleSize 1 = full size; 4 = quarter size per side (for small thumbnails).
    private fun loadImageFromAssets(filename: String, sampleSize: Int = 1): Bitmap {
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        assets.open("story_package/images/$filename").use { stream ->
            return BitmapFactory.decodeStream(stream, null, options)!!
        }
    }
}

// ---------------------------------------------------------------------
// Screen 1: today's chapter.
// ---------------------------------------------------------------------
@Composable
fun ChapterScreen(
    storyTitle: String,
    chapter: Chapter,
    totalDays: Int,
    isStoryComplete: Boolean,
    bitmap: Bitmap,
    statusMessage: String,
    onSetLockScreenClick: () -> Unit,
    onOpenGallery: () -> Unit,
    isDebug: Boolean,
    debugDay: Int,
    onDebugJump: (Int) -> Unit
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

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onSetLockScreenClick) {
                Text("Set as lock screen")
            }
            OutlinedButton(onClick = onOpenGallery) {
                Text("Gallery")
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = statusMessage,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp)
        )

        if (isDebug) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Debug: test day " + (if (debugDay > totalDays) "complete" else "$debugDay"),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val pad = PaddingValues(horizontal = 4.dp)
                OutlinedButton(
                    onClick = { onDebugJump(debugDay - 1) },
                    contentPadding = pad,
                    modifier = Modifier.weight(1f)
                ) { Text("Prev", fontSize = 12.sp) }
                OutlinedButton(
                    onClick = { onDebugJump(debugDay + 1) },
                    contentPadding = pad,
                    modifier = Modifier.weight(1f)
                ) { Text("Next", fontSize = 12.sp) }
                OutlinedButton(
                    onClick = { onDebugJump(totalDays + 1) },
                    contentPadding = pad,
                    modifier = Modifier.weight(1f)
                ) { Text("Complete", fontSize = 12.sp) }
                OutlinedButton(
                    onClick = { onDebugJump(1) },
                    contentPadding = pad,
                    modifier = Modifier.weight(1f)
                ) { Text("Day 1", fontSize = 12.sp) }
            }
        }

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

// ---------------------------------------------------------------------
// Screen 2 (Phase 8): gallery of unlocked chapters + completion summary.
// ---------------------------------------------------------------------
@Composable
fun GalleryScreen(
    story: StoryPackage,
    currentDay: Int,
    isStoryComplete: Boolean,
    loadThumbnail: (String) -> Bitmap,
    onOpenChapter: (Int) -> Unit,
    onBack: () -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                OutlinedButton(onClick = onBack) { Text("Back") }
                Spacer(modifier = Modifier.height(8.dp))
                Text(text = story.title, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = "$currentDay of ${story.totalDays} chapters unlocked",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (isStoryComplete) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                StorySummary(story)
            }
        }

        items(story.chapters) { ch ->
            val unlocked = ch.day <= currentDay
            val shape = RoundedCornerShape(8.dp)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (unlocked) {
                    val thumb = remember(ch.imageFile) { loadThumbnail(ch.imageFile) }
                    Image(
                        bitmap = thumb.asImageBitmap(),
                        contentDescription = ch.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(9f / 16f)
                            .clip(shape)
                            .clickable { onOpenChapter(ch.day) }
                    )
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(9f / 16f)
                            .clip(shape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Text("Locked", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(text = "Day ${ch.day}", fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun StorySummary(story: StoryPackage) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(16.dp)
    ) {
        Text("Story complete", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        if (story.characterNames.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text("Characters: " + story.characterNames.joinToString(", "), fontSize = 13.sp)
        }
        if (story.ending.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text("Ending: " + story.ending, fontSize = 13.sp)
        }
    }
}

// ---------------------------------------------------------------------
// Screen 3 (Phase 8): read one chapter.
// ---------------------------------------------------------------------
@Composable
fun ReaderScreen(
    chapter: Chapter,
    totalDays: Int,
    bitmap: Bitmap,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onBack) { Text("Back") }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "Day ${chapter.day} of $totalDays",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(text = chapter.title, fontSize = 22.sp, fontWeight = FontWeight.Bold)

        Spacer(modifier = Modifier.height(12.dp))

        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = chapter.title,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
        )

        Spacer(modifier = Modifier.height(16.dp))

        Text(text = chapter.beat, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 8.dp))

        Spacer(modifier = Modifier.height(32.dp))
    }
}
