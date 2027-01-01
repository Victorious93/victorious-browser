package com.victorious.browser.browser

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.victorious.browser.R

/** Sentinel URL for a fresh tab; never loaded into WebView. */
const val NEW_TAB_URL = "victorious://newtab"
fun isNewTabUrl(url: String?): Boolean =
    url.isNullOrBlank() || url.equals(NEW_TAB_URL, ignoreCase = true)

private enum class HomeGlyph { BOOKMARK, FAVORITE, HISTORY, DOWNLOAD, READ, SHARE, TOOLS }

/** Browser-first home: explicit local actions rather than a wall of advanced tools. */
@Composable
fun NewTabPage(
    isPrivate: Boolean,
    onShowAllTools: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenBookmarks: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenReadingList: () -> Unit,
    onShare: () -> Unit,
    searchEngineLabel: String,
) {
    Column(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Image(
            painter = painterResource(R.drawable.victorious_home_mark),
            contentDescription = "Victorious artwork",
            modifier = Modifier.size(128.dp).clip(RoundedCornerShape(22.dp)),
        )
        Text(
            if (isPrivate) "Private browsing" else "Victorious Browser",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Text(
            if (isPrivate) "Private tabs are not saved in history" else "Your web. Your rules.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Text(
            "Search with $searchEngineLabel",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HomeTile("Bookmarks", HomeGlyph.BOOKMARK, onOpenBookmarks, Modifier.weight(1f))
            HomeTile("Favorites", HomeGlyph.FAVORITE, onOpenFavorites, Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HomeTile("History", HomeGlyph.HISTORY, onOpenHistory, Modifier.weight(1f))
            HomeTile("Downloads", HomeGlyph.DOWNLOAD, onOpenDownloads, Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HomeTile("Reading list", HomeGlyph.READ, onOpenReadingList, Modifier.weight(1f))
            HomeTile("Share", HomeGlyph.SHARE, onShare, Modifier.weight(1f))
        }
        Spacer(Modifier.height(4.dp))
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                .clickable(role = Role.Button, onClick = onShowAllTools),
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                HomeIcon(HomeGlyph.TOOLS)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text("Fleet tools", style = MaterialTheme.typography.titleMedium)
                    Text("Open your workspace", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("›", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun HomeTile(label: String, glyph: HomeGlyph, onClick: () -> Unit, modifier: Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = 78.dp).padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        ) {
            HomeIcon(glyph)
            Text(label, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun HomeIcon(glyph: HomeGlyph) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(26.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.8.dp.toPx()
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, Offset(x1*w, y1*h), Offset(x2*w, y2*h), stroke, StrokeCap.Round)
        fun outline(points: List<Pair<Float, Float>>, close: Boolean = false) {
            val p = Path().apply {
                moveTo(points.first().first*w, points.first().second*h)
                points.drop(1).forEach { lineTo(it.first*w, it.second*h) }
                if (close) this.close()
            }
            drawPath(p, color, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        when (glyph) {
            HomeGlyph.BOOKMARK -> outline(listOf(.23f to .1f, .77f to .1f, .77f to .9f, .5f to .68f, .23f to .9f), true)
            HomeGlyph.FAVORITE -> {
                val p = Path().apply {
                    moveTo(.5f*w, .86f*h)
                    cubicTo(.35f*w,.72f*h,.11f*w,.53f*h,.11f*w,.31f*h)
                    cubicTo(.11f*w,.08f*h,.39f*w,.08f*h,.5f*w,.28f*h)
                    cubicTo(.61f*w,.08f*h,.89f*w,.08f*h,.89f*w,.31f*h)
                    cubicTo(.89f*w,.53f*h,.65f*w,.72f*h,.5f*w,.86f*h)
                }
                drawPath(p, color, style = Stroke(stroke))
            }
            HomeGlyph.HISTORY -> {
                drawCircle(color, w*.34f, Offset(w*.5f,h*.5f), style = Stroke(stroke))
                line(.5f,.3f,.5f,.51f); line(.5f,.51f,.67f,.61f)
            }
            HomeGlyph.DOWNLOAD -> {
                line(.5f,.12f,.5f,.65f); outline(listOf(.29f to .45f,.5f to .67f,.71f to .45f))
                outline(listOf(.16f to .72f,.16f to .88f,.84f to .88f,.84f to .72f))
            }
            HomeGlyph.READ -> {
                outline(listOf(.18f to .12f,.82f to .12f,.82f to .88f,.18f to .88f),true)
                line(.32f,.32f,.68f,.32f); line(.32f,.49f,.68f,.49f); line(.32f,.66f,.56f,.66f)
            }
            HomeGlyph.SHARE -> {
                line(.24f,.5f,.72f,.22f); line(.24f,.5f,.72f,.78f)
                listOf(.2f to .5f,.78f to .18f,.78f to .82f).forEach { (x,y) ->
                    drawCircle(color,w*.095f,Offset(x*w,y*h),style = Stroke(stroke))
                }
            }
            HomeGlyph.TOOLS -> {
                outline(listOf(.5f to .12f,.88f to .36f,.5f to .6f,.12f to .36f), true)
                outline(listOf(.12f to .57f,.5f to .81f,.88f to .57f))
            }
        }
    }
}
