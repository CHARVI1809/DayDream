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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.util.Calendar

// ---------------------------------------------------------------------
// Data classes -- what we read out of stories/<id>/story_package.json.
// ---------------------------------------------------------------------
data class Chapter(
    val day: Int,
    val title: String,
    val beat: String,
    val imageFile: String
)

data class StoryPackage(
    val id: String,
    val genre: String,
    val title: String,
    val totalDays: Int,
    val ending: String,
    val characterNames: List<String>,
    val chapters: List<Chapter>
)

// ---------------------------------------------------------------------
// Preferences. Progress is saved PER STORY, so switching stories and
// coming back resumes where you were.
// ---------------------------------------------------------------------
private const val PREFS_NAME = "daydream_prefs"
private const val KEY_SELECTED_STORY = "selected_story_id"
private const val KEY_LAST_WALLPAPER = "last_wallpaper"   // stored as "<storyId>:<day>"
private const val LOG_TAG = "DayDream"

private fun startKey(storyId: String) = "start_date_$storyId"

// ---------------------------------------------------------------------
// Date-gating logic (Phase 6), now per story.
// ---------------------------------------------------------------------
private fun todayMidnightMillis(): Long {
    val cal = Calendar.getInstance()
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

private fun getOrCreateStartDate(prefs: SharedPreferences, storyId: String): Long {
    val existing = prefs.getLong(startKey(storyId), -1L)
    if (existing != -1L) return existing

    val newStart = todayMidnightMillis()
    prefs.edit().putLong(startKey(storyId), newStart).apply()
    return newStart
}

private fun computeCurrentDay(startDateMillis: Long, totalDays: Int): Int {
    val msPerDay = 24L * 60L * 60L * 1000L
    val daysSinceStart = ((todayMidnightMillis() - startDateMillis) / msPerDay).toInt() + 1
    return daysSinceStart.coerceIn(1, totalDays)
}

// ---------------------------------------------------------------------
// Lock screen wallpaper (Phase 7). Returns null on success, else an error.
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

// ---------------------------------------------------------------------
// Loading stories from assets/stories/<id>/ (Phase 10).
// ---------------------------------------------------------------------
private fun listStoryIds(context: Context): List<String> {
    val folders = context.assets.list("stories") ?: return emptyList()
    return folders
        .filter { id -> context.assets.list("stories/$id")?.contains("story_package.json") == true }
        .sorted()
}

private fun loadStoryPackage(context: Context, id: String): StoryPackage {
    val jsonText = context.assets.open("stories/$id/story_package.json")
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

    // "genre" is added by archive_story.py; fall back to the folder name.
    val genre = root.optString("genre", "").ifBlank {
        id.replace("_", " ").replaceFirstChar { it.uppercase() }
    }

    return StoryPackage(
        id = id,
        genre = genre,
        title = root.getString("title"),
        totalDays = root.getInt("total_days"),
        ending = root.optString("ending", ""),
        characterNames = names,
        chapters = chapters
    )
}

// sampleSize 1 = full size; 4 = quarter size per side (for small thumbnails).
private fun loadImage(context: Context, storyId: String, filename: String, sampleSize: Int = 1): Bitmap {
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    context.assets.open("stories/$storyId/images/$filename").use { stream ->
        return BitmapFactory.decodeStream(stream, null, options)!!
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        // Debug controls only appear in debug builds (the ones Android Studio installs).
        val isDebug = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val context = LocalContext.current
                    val storyIds = remember { listStoryIds(context) }
                    var selectedId by remember {
                        mutableStateOf(prefs.getString(KEY_SELECTED_STORY, null))
                    }

                    val current = selectedId
                    if (current == null || current !in storyIds) {
                        StoryPickerScreen(
                            storyIds = storyIds,
                            onPick = { id ->
                                prefs.edit().putString(KEY_SELECTED_STORY, id).apply()
                                selectedId = id
                            }
                        )
                    } else {
                        StoryRoot(
                            storyId = current,
                            prefs = prefs,
                            isDebug = isDebug,
                            onChangeStory = { selectedId = null }
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------
// One story's whole experience: Today -> Gallery -> Reader.
// ---------------------------------------------------------------------
@Composable
private fun StoryRoot(
    storyId: String,
    prefs: SharedPreferences,
    isDebug: Boolean,
    onChangeStory: () -> Unit
) {
    val context = LocalContext.current
    val msPerDay = 24L * 60L * 60L * 1000L

    val story = remember(storyId) { loadStoryPackage(context, storyId) }
    var startMillis by remember(storyId) { mutableStateOf(getOrCreateStartDate(prefs, storyId)) }

    val currentDay = computeCurrentDay(startMillis, story.totalDays)
    val isStoryComplete = currentDay >= story.totalDays &&
            computeCurrentDay(startMillis, Int.MAX_VALUE) > story.totalDays
    val chapter = story.chapters.first { it.day == currentDay }
    val bitmap = remember(storyId, currentDay) { loadImage(context, storyId, chapter.imageFile) }

    var status by remember(storyId) { mutableStateOf("") }

    // Automatic: set the lock screen once per unlocked day of this story.
    LaunchedEffect(storyId, currentDay) {
        val marker = "$storyId:$currentDay"
        if (prefs.getString(KEY_LAST_WALLPAPER, null) != marker) {
            val error = setLockScreenWallpaper(context, bitmap)
            if (error == null) {
                prefs.edit().putString(KEY_LAST_WALLPAPER, marker).apply()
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
        prefs.edit().putLong(startKey(storyId), startMillis).apply()
    }

    var showGallery by remember(storyId) { mutableStateOf(false) }
    var readerDay by remember(storyId) { mutableStateOf<Int?>(null) }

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
                bitmap = remember(storyId, openDay) { loadImage(context, storyId, ch.imageFile) },
                onBack = { readerDay = null }
            )
        }

        showGallery -> GalleryScreen(
            story = story,
            currentDay = currentDay,
            isStoryComplete = isStoryComplete,
            loadThumbnail = { file -> loadImage(context, storyId, file, sampleSize = 4) },
            onOpenChapter = { readerDay = it },
            onBack = { showGallery = false }
        )

        else -> ChapterScreen(
            story = story,
            chapter = chapter,
            isStoryComplete = isStoryComplete,
            bitmap = bitmap,
            statusMessage = status,
            onSetLockScreenClick = {
                val error = setLockScreenWallpaper(context, bitmap)
                status = if (error == null) {
                    prefs.edit().putString(KEY_LAST_WALLPAPER, "$storyId:$currentDay").apply()
                    "Lock screen set for Day $currentDay. Lock the phone to check."
                } else {
                    "Couldn't set lock screen: $error"
                }
            },
            onOpenGallery = { showGallery = true },
            onChangeStory = onChangeStory,
            isDebug = isDebug,
            debugDay = debugDay,
            onDebugJump = jumpToDay
        )
    }
}

// ---------------------------------------------------------------------
// Screen 0 (Phase 10): pick a story / genre.
// ---------------------------------------------------------------------
@Composable
fun StoryPickerScreen(
    storyIds: List<String>,
    onPick: (String) -> Unit
) {
    val context = LocalContext.current

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column {
                Text("\uD83C\uDF19 DayDream", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Let your screen tell you a story",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text("Choose your story", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        if (storyIds.isEmpty()) {
            item { Text("No stories found in the app assets.") }
        }

        items(storyIds) { id ->
            val pkg = remember(id) { loadStoryPackage(context, id) }
            val cover = remember(id) { loadImage(context, id, pkg.chapters.first().imageFile, sampleSize = 4) }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .clickable { onPick(id) }
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    bitmap = cover.asImageBitmap(),
                    contentDescription = pkg.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(72.dp)
                        .aspectRatio(9f / 16f)
                        .clip(RoundedCornerShape(8.dp))
                )
                Column {
                    Text(pkg.genre, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(pkg.title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("${pkg.totalDays} chapters", fontSize = 13.sp)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------
// Screen 1: today's chapter.
// ---------------------------------------------------------------------
@Composable
fun ChapterScreen(
    story: StoryPackage,
    chapter: Chapter,
    isStoryComplete: Boolean,
    bitmap: Bitmap,
    statusMessage: String,
    onSetLockScreenClick: () -> Unit,
    onOpenGallery: () -> Unit,
    onChangeStory: () -> Unit,
    isDebug: Boolean,
    debugDay: Int,
    onDebugJump: (Int) -> Unit
) {
    val totalDays = story.totalDays

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "${story.genre} \u00B7 ${story.title}",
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

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onOpenGallery) { Text("Gallery") }
            OutlinedButton(onClick = onChangeStory) { Text("Change story") }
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
