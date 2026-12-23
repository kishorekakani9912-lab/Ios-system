package com.example.ioslauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------- Activity ----------

class MainActivity : ComponentActivity() {
    private val apps = mutableStateOf<List<AppInfo>>(emptyList())
    private val homePresses = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(0),
            navigationBarStyle = SystemBarStyle.dark(0)
        )
        setContent {
            BackHandler { }   // a launcher must not close on Back
            HomeScreen(apps.value, homePresses.intValue, ::launchApp)
        }
    }

    // Reload so installs and uninstalls show up
    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            apps.value = withContext(Dispatchers.IO) { AppRepository.load(applicationContext) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        homePresses.intValue++   // Home button returns to page 1
    }

    private fun launchApp(app: AppInfo) {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(app.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        runCatching { startActivity(intent) }
    }
}

// ---------- App data ----------

data class AppInfo(
    val label: String,
    val component: ComponentName,
    val icon: ImageBitmap,
    val category: String,
    val role: String?          // "phone", "camera", etc. for core apps
)

object AppRepository {
    val dockRoles = listOf("phone", "messages", "browser", "camera")

    private fun selector(category: String) =
        Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, category)

    private val roleIntents = mapOf(
        "phone" to Intent(Intent.ACTION_DIAL),
        "messages" to selector(Intent.CATEGORY_APP_MESSAGING),
        "camera" to Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
        "settings" to Intent(Settings.ACTION_SETTINGS),
        "gallery" to selector(Intent.CATEGORY_APP_GALLERY),
        "browser" to selector(Intent.CATEGORY_APP_BROWSER),
        "calculator" to selector(Intent.CATEGORY_APP_CALCULATOR)
    )

    /** Slow (decodes icons): call off the main thread. */
    fun load(context: Context): List<AppInfo> {
        val pm = context.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = pm.queryIntentActivities(main, 0)
            .filter { it.activityInfo.packageName != context.packageName }
        val installed = activities.map { it.activityInfo.packageName }.toSet()

        // package -> role, preferring the user's default app for each role
        val roles = mutableMapOf<String, String>()
        roleIntents.forEach { (role, intent) ->
            val preferred = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName
            val pkg = preferred?.takeIf { it in installed }
                ?: pm.queryIntentActivities(intent, 0)
                    .map { it.activityInfo.packageName }
                    .firstOrNull { it in installed }
            if (pkg != null) roles.putIfAbsent(pkg, role)
        }

        val used = mutableSetOf<String>()   // one custom icon per role
        return activities.map { info ->
            val pkg = info.activityInfo.packageName
            val role = roles[pkg]?.takeIf { used.add(it) }
            AppInfo(
                label = info.loadLabel(pm).toString(),
                component = ComponentName(pkg, info.activityInfo.name),
                icon = (role?.let { drawIosIcon(it) } ?: info.loadIcon(pm).toBitmap(168, 168)).asImageBitmap(),
                category = categoryName(info.activityInfo.applicationInfo.category),
                role = role
            )
        }.sortedBy { it.label.lowercase() }
    }

    private fun categoryName(c: Int) = when (c) {
        ApplicationInfo.CATEGORY_GAME -> "Games"
        ApplicationInfo.CATEGORY_SOCIAL -> "Social"
        ApplicationInfo.CATEGORY_AUDIO, ApplicationInfo.CATEGORY_VIDEO -> "Entertainment"
        ApplicationInfo.CATEGORY_IMAGE -> "Photos"
        ApplicationInfo.CATEGORY_PRODUCTIVITY -> "Productivity"
        ApplicationInfo.CATEGORY_MAPS -> "Travel"
        ApplicationInfo.CATEGORY_NEWS -> "News"
        else -> "Other"
    }
}

// ---------- Icons drawn in code (original designs, no image files) ----------

private fun drawIosIcon(role: String): Bitmap {
    val bitmap = Bitmap.createBitmap(168, 168, Bitmap.Config.ARGB_8888)
    val c = Canvas(bitmap)
    c.scale(168f / 108f, 168f / 108f)          // draw on a 108 x 108 grid
    val p = Paint(Paint.ANTI_ALIAS_FLAG)

    fun color(hex: String) { p.color = android.graphics.Color.parseColor(hex) }
    fun box(l: Int, t: Int, r: Int, b: Int, radius: Int = 4) =
        c.drawRoundRect(RectF(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat()), radius.toFloat(), radius.toFloat(), p)
    fun dot(x: Int, y: Int, r: Int) = c.drawCircle(x.toFloat(), y.toFloat(), r.toFloat(), p)
    fun shape(vararg v: Int) {
        val path = Path().apply {
            moveTo(v[0].toFloat(), v[1].toFloat())
            for (i in 2 until v.size step 2) lineTo(v[i].toFloat(), v[i + 1].toFloat())
            close()
        }
        c.drawPath(path, p)
    }

    val background = when (role) {
        "phone" -> "#1F9D55"
        "messages" -> "#0F9D8A"
        "camera" -> "#55606E"
        "gallery" -> "#7C4DCC"
        "browser" -> "#2563EB"
        "calculator" -> "#D9730D"
        else -> "#6B7280"
    }
    color(background)
    box(0, 0, 108, 108, 24)
    color("#FFFFFF")

    when (role) {
        "phone" -> {                               // handset
            p.style = Paint.Style.STROKE
            p.strokeWidth = 13f
            p.strokeCap = Paint.Cap.ROUND
            c.drawPath(Path().apply { moveTo(35f, 30f); cubicTo(28f, 50f, 58f, 80f, 78f, 73f) }, p)
            p.strokeWidth = 19f
            c.drawLine(35f, 30f, 40f, 39f, p)
            c.drawLine(78f, 73f, 69f, 68f, p)
        }
        "messages" -> { box(22, 26, 86, 70, 18); shape(36, 66, 32, 86, 54, 68) }
        "camera" -> {
            box(20, 36, 88, 80, 9); box(40, 26, 68, 42)
            color(background); dot(54, 58, 15)
            color("#FFFFFF"); dot(54, 58, 8)
        }
        "gallery" -> {
            box(20, 26, 88, 82, 9)
            color(background)
            shape(27, 75, 46, 49, 57, 63, 66, 54, 81, 75)
            dot(70, 40, 6)
        }
        "browser" -> {                             // compass
            dot(54, 54, 34)
            color(background); dot(54, 54, 28)
            color("#FFFFFF"); shape(74, 34, 60, 60, 34, 74, 48, 48)
        }
        "calculator" -> {
            box(30, 20, 78, 88, 8)
            color(background)
            box(37, 28, 71, 43)
            for (x in listOf(37, 50, 63)) for (y in listOf(51, 64, 75)) box(x, y, x + 8, y + 8, 2)
        }
        else -> {                                  // settings sliders
            for ((y, x) in listOf(34 to 42, 54 to 68, 74 to 36)) {
                box(22, y - 3, 86, y + 3); dot(x, y, 9)
            }
        }
    }
    return bitmap
}

// ---------- UI ----------

private val Glass = Color.White.copy(alpha = 0.25f)
private val LabelStyle = TextStyle(Color.White, 12.sp, shadow = Shadow(Color.Black, blurRadius = 6f))

@Composable
fun HomeScreen(apps: List<AppInfo>, homePresses: Int, onLaunch: (AppInfo) -> Unit) {
    val dock = AppRepository.dockRoles.mapNotNull { r -> apps.find { it.role == r } }
    val rest = apps - dock.toSet()

    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val rows = ((maxHeight - 150.dp) / 100.dp).toInt().coerceIn(1, 6)
        val pages = rest.chunked(rows * 4)
        val pager = rememberPagerState { pages.size + 1 }   // +1 = App Library
        LaunchedEffect(homePresses) { pager.animateScrollToPage(0) }

        Column {
            HorizontalPager(pager, Modifier.weight(1f)) { page ->
                if (page < pages.size) {
                    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
                        pages[page].chunked(4).forEach { row ->
                            Row(Modifier.height(100.dp)) {
                                row.forEach { AppIcon(it, onLaunch, Modifier.weight(1f)) }
                                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                } else AppLibrary(apps, onLaunch)
            }
            // Page dots
            Row(Modifier.align(Alignment.CenterHorizontally).padding(8.dp)) {
                repeat(pager.pageCount) {
                    val color = if (it == pager.currentPage) Color.White else Glass
                    Box(Modifier.padding(4.dp).size(7.dp).clip(RoundedCornerShape(50)).background(color))
                }
            }
            // Fixed dock, hidden on App Library as on iPhone
            if (pager.currentPage < pages.size) {
                Row(
                    Modifier.padding(12.dp).fillMaxWidth()
                        .clip(RoundedCornerShape(32.dp)).background(Glass).padding(vertical = 14.dp)
                ) {
                    dock.forEach { AppIcon(it, onLaunch, Modifier.weight(1f), showLabel = false) }
                }
            }
        }
    }
}

@Composable
fun AppIcon(app: AppInfo, onLaunch: (AppInfo) -> Unit, modifier: Modifier = Modifier, showLabel: Boolean = true) {
    Column(modifier.clickable { onLaunch(app) }, horizontalAlignment = Alignment.CenterHorizontally) {
        Image(app.icon, app.label, Modifier.size(60.dp).clip(RoundedCornerShape(14.dp)))
        if (showLabel) Text(
            app.label, Modifier.padding(top = 5.dp, start = 2.dp, end = 2.dp),
            style = LabelStyle, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AppLibrary(apps: List<AppInfo>, onLaunch: (AppInfo) -> Unit) {
    var open by remember { mutableStateOf<String?>(null) }
    val groups = apps.groupBy { it.category }.toSortedMap()

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("App Library", Modifier.padding(vertical = 12.dp), style = LabelStyle,
            fontSize = 28.sp, fontWeight = FontWeight.Bold)
        LazyVerticalGrid(
            GridCells.Fixed(2),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(groups.keys.toList()) { name ->
                Column(Modifier.clickable { open = name }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Column(
                        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(24.dp))
                            .background(Glass).padding(10.dp),
                        verticalArrangement = Arrangement.SpaceEvenly
                    ) {
                        groups.getValue(name).take(4).chunked(2).forEach { pair ->
                            Row {
                                pair.forEach { AppIcon(it, onLaunch, Modifier.weight(1f), showLabel = false) }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    Text(name, Modifier.padding(top = 6.dp), style = LabelStyle)
                }
            }
        }
    }

    // Tap a folder's background or name to see everything in it
    open?.let { name ->
        Dialog(onDismissRequest = { open = null }) {
            LazyVerticalGrid(
                GridCells.Fixed(3),
                Modifier.heightIn(max = 480.dp).clip(RoundedCornerShape(28.dp))
                    .background(Color(0xE63A3A3C)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(groups[name].orEmpty()) { AppIcon(it, { app -> open = null; onLaunch(app) }) }
            }
        }
    }
}
