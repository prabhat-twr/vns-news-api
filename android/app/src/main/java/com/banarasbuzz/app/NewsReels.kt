package com.banarasbuzz.app

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

/** Varanasi stories only, newest first, for the vertical news view. */
fun varanasiNews(news: List<NewsItem>): List<NewsItem> =
    news.filter { it.cityId == "varanasi" }.sortedByDescending { it.timestamp }

/**
 * Full-screen vertical news, one story per screen, swipe up for the next (Inshorts style).
 * Picture on top, headline and short summary below, "पूरी खबर पढ़ें" opens the source.
 */
@Composable
fun NewsReels(news: List<NewsItem>, startIndex: Int, actions: AppActions, onClose: () -> Unit) {
    val context = LocalContext.current
    val pager = rememberPagerState(initialPage = startIndex) { news.size }
    BackHandler(onBack = onClose)
    ImmersiveMode()

    Box(
        Modifier
            .fillMaxSize()
            .background(BB.Cream)
    ) {
        VerticalPager(state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
            NewsPage(news[page], page, news.size, actions)
        }

        // Top bar over the picture
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.displayCutout)
                .background(Brush.verticalGradient(listOf(Color(0x99000000), Color.Transparent)))
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "वापस", tint = Color.White)
            }
            Text(
                "वाराणसी खबरें",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = {
                val n = news[pager.currentPage]
                val send = Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, listOfNotNull(n.title, n.sourceUrl).joinToString("\n"))
                runCatching { context.startActivity(Intent.createChooser(send, null)) }
            }) {
                Icon(Icons.Filled.Share, contentDescription = "शेयर", tint = Color.White)
            }
        }
    }
}

@Composable
private fun NewsPage(n: NewsItem, index: Int, total: Int, actions: AppActions) {
    Column(Modifier.fillMaxSize()) {
        // Picture: top ~40% of the screen
        Box(
            Modifier
                .fillMaxWidth()
                .weight(0.42f)
        ) {
            if (n.imageUrl != null) {
                AsyncImage(
                    model = n.imageUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                BanarasScene(sceneFor(index), Modifier.fillMaxSize())
            }
            if (n.isBreaking) {
                Text(
                    "ब्रेकिंग",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(14.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(BB.Heart)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }

        // Story
        Column(
            Modifier
                .fillMaxWidth()
                .weight(0.58f)
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .background(Color.White)
                .padding(horizontal = 20.dp, vertical = 18.dp)
        ) {
            Text(
                n.title,
                fontSize = 21.sp,
                lineHeight = 29.sp,
                fontWeight = FontWeight.ExtraBold,
                color = BB.Ink,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                n.summary,
                fontSize = 16.sp,
                lineHeight = 25.sp,
                color = BB.InkSoft,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.weight(1f))
            Text(
                listOf(n.sourceName, timeAgo(n.timestamp)).filter { it.isNotBlank() }.joinToString(" • "),
                fontSize = 12.5.sp,
                color = BB.Muted,
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (n.sourceUrl != null) {
                    Text(
                        "पूरी खबर पढ़ें  →",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(BB.Saffron)
                            .clickable { actions.open(n.sourceUrl) }
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                Text("${index + 1} / $total", fontSize = 12.sp, color = BB.Muted)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "↑ अगली खबर के लिए ऊपर स्वाइप करें",
                fontSize = 11.5.sp,
                color = BB.Muted,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}

private fun sceneFor(i: Int) = when (i % 3) {
    0 -> Scene.DAWN
    1 -> Scene.DUSK
    else -> Scene.NIGHT
}

/** Saffron "swipe to read" banner that opens the vertical news view. */
@Composable
fun NewsReelsButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.horizontalGradient(listOf(BB.Saffron, BB.Gold)))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("📲", fontSize = 22.sp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("वाराणसी खबरें — स्वाइप करके पढ़ें", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text("एक स्क्रीन, एक खबर", color = Color(0xEEFFFFFF), fontSize = 12.5.sp)
        }
        Text("→", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}
