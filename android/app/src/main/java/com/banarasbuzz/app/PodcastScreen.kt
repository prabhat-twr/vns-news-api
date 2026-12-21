package com.banarasbuzz.app

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Daily Podcast: the Banaras Buzz News bulletin (podcast.json), Hindi or English.
 * Episodes play through YouTube's own embedded player, like Shorts; the same
 * episodes are on YouTube Music under the show's playlist.
 */
@Composable
fun PodcastScreen(vm: FeedViewModel, actions: AppActions) {
    val pod = vm.feed.podcast
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(0) }
    var playingId by rememberSaveable { mutableStateOf<String?>(null) }
    val lang = if (tab == 1) "en" else "hi"
    val list = pod.episodes.filter { it.lang == lang }
    val play = list.firstOrNull { it.youtubeId == playingId } ?: list.firstOrNull()

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Daily Podcast", onBack = actions.back)
        Text(
            "🎙️ ${pod.show} — बनारस का रोज़ का समाचार बुलेटिन, करीब 10 मिनट।",
            color = BB.Muted,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        UnderlineTabs(listOf("हिंदी", "English"), tab) { tab = it }
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (play == null) {
                item(key = "empty") { EmptyNote("अभी कोई episode नहीं है।") }
            } else {
                item(key = "player") {
                    Column {
                        // Square cover video, like the web player; capped so controls stay reachable.
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 420.dp)
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color.Black)
                        ) {
                            PodcastEmbed(play.youtubeId, Modifier.fillMaxSize())
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            play.title,
                            fontWeight = FontWeight.Bold,
                            color = BB.Ink,
                            fontSize = 15.5.sp,
                            lineHeight = 21.sp,
                        )
                        val meta = listOf(
                            parseIsoDate(play.date)?.let { hindiLongDate(it) } ?: "",
                            play.duration,
                        ).filter { it.isNotBlank() }.joinToString(" • ")
                        if (meta.isNotBlank()) {
                            Text(meta, color = BB.Muted, fontSize = 12.5.sp)
                        }
                    }
                }
                if (list.size > 1) {
                    item(key = "older-title") { SectionTitle("पुराने episodes") }
                    items(list, key = { it.id }) { e ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White)
                                .clickable { playingId = e.youtubeId }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(if (e.youtubeId == play.youtubeId) "▶️" else "🎧", fontSize = 20.sp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    e.title,
                                    fontWeight = FontWeight.SemiBold,
                                    color = BB.Ink,
                                    fontSize = 14.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val meta = listOf(
                                    parseIsoDate(e.date)?.let { hindiShortDate(it) } ?: "",
                                    e.duration,
                                ).filter { it.isNotBlank() }.joinToString(" • ")
                                if (meta.isNotBlank()) {
                                    Text(meta, color = BB.Muted, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
            pod.playlistId?.let { playlistId ->
                item(key = "youtube-music") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(BB.Tile)
                            .clickable {
                                openExternally(context, "https://www.youtube.com/playlist?list=$playlistId")
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("▶️", fontSize = 20.sp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "YouTube Music पर सुनें",
                                fontWeight = FontWeight.Bold,
                                color = BB.Ink,
                                fontSize = 15.sp,
                            )
                            Text("सभी episodes एक जगह", color = BB.Muted, fontSize = 12.5.sp)
                        }
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = BB.Saffron,
                        )
                    }
                }
            }
        }
    }
}

/**
 * One episode in YouTube's embedded player, controls on and no loop (unlike Shorts).
 * The page gets a real https base URL so YouTube receives a referrer; without one
 * the embed refuses to play ("Error 153").
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PodcastEmbed(videoId: String, modifier: Modifier) {
    val context = LocalContext.current
    val webView = remember(videoId) {
        WebView(context).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                // Taps on the YouTube logo, channel name etc. open the YouTube app instead of
                // replacing the player inside our screen.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (!request.isForMainFrame) return false
                    openExternally(context, request.url.toString())
                    return true
                }
            }
            loadDataWithBaseURL(
                "https://prabhat-twr.github.io/",
                podcastEmbedHtml(videoId),
                "text/html",
                "utf-8",
                null,
            )
        }
    }

    // Pause the video when the app goes to the background.
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(webView, lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, e ->
            when (e) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> webView.onPause()
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> webView.onResume()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            webView.destroy()
        }
    }
    AndroidView(factory = { webView }, modifier = modifier)
}

internal fun podcastEmbedHtml(videoId: String): String {
    val id = videoId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
    val src = "https://www.youtube.com/embed/$id?playsinline=1&controls=1&rel=0" +
        "&modestbranding=1&origin=https://prabhat-twr.github.io"
    return """
        <!DOCTYPE html><html><head>
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <style>html,body{margin:0;width:100%;height:100%;background:#000;overflow:hidden}
        iframe{position:fixed;left:0;top:0;width:100%;height:100%;border:0}</style>
        </head><body>
        <iframe id="p" src="$src" allow="autoplay; encrypted-media; picture-in-picture"
          allowfullscreen referrerpolicy="strict-origin-when-cross-origin"></iframe>
        </body></html>
    """.trimIndent()
}
