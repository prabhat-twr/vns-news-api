package com.banarasbuzz.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.AsyncImage

fun shortWatchUrl(id: String) = "https://www.youtube.com/shorts/$id"

/** "1.2K", "3.4M" style view counts. */
fun compactViews(n: Long): String = when {
    n >= 1_000_000 -> String.format(java.util.Locale.US, "%.1fM", n / 1_000_000.0).replace(".0M", "M")
    n >= 1_000 -> String.format(java.util.Locale.US, "%.1fK", n / 1_000.0).replace(".0K", "K")
    else -> n.toString()
}

/** Home strip of Shorts. Tapping one opens the reels player at that Short. */
@Composable
fun ShortsRow(vm: FeedViewModel) {
    val shorts = vm.feed.shorts
    if (shorts.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().padding(end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionTitle("🎬 बनारस Reels", Modifier.weight(1f))
        Text(
            "▶ देखें",
            color = BB.Saffron,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { vm.playingShort = 0 }
                .padding(8.dp),
        )
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        itemsIndexed(shorts.take(15), key = { _, s -> s.id }) { i, s ->
            ShortCard(s, Modifier.width(124.dp)) { vm.playingShort = i }
        }
    }
}

@Composable
private fun ShortCard(s: ShortVideo, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .aspectRatio(9f / 16f)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF1E1410))
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = s.thumbnail,
            contentDescription = s.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)), startY = 180f))
        )
        Icon(
            Icons.Filled.PlayArrow,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .size(26.dp)
                .clip(CircleShape)
                .background(Color(0x66000000))
                .padding(3.dp),
        )
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(8.dp)
        ) {
            Text(
                s.title,
                color = Color.White,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 16.sp,
            )
            if (s.views > 0) Text(compactViews(s.views) + " views", color = Color(0xDDFFFFFF), fontSize = 10.5.sp)
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Hides the status and navigation bars while on screen (a swipe from the edge shows them briefly). */
@Composable
fun ImmersiveMode() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val window = context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/**
 * Reels-style player: edge to edge with the status and navigation bars hidden, one Short per
 * screen, swipe up for the next. Title, channel and actions sit over the video like Instagram Reels.
 */
@Composable
fun ShortsPlayer(shorts: List<ShortVideo>, startIndex: Int, onClose: () -> Unit) {
    val context = LocalContext.current
    val pager = rememberPagerState(initialPage = startIndex) { shorts.size }
    BackHandler(onBack = onClose)

    ImmersiveMode()

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        VerticalPager(state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
            val s = shorts[page]
            Box(Modifier.fillMaxSize()) {
                // Neighbours show their thumbnail; only the settled page plays, so one video at a time.
                AsyncImage(
                    model = s.thumbnail,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                if (page == pager.settledPage) {
                    var paused by remember(s.id) { mutableStateOf(false) }
                    YouTubeEmbed(s.id, paused, Modifier.fillMaxSize())
                    // Touch layer over the video: tap pauses/plays, vertical drags go to the pager
                    // (the WebView itself never sees touches, so it can't steal the swipe).
                    Box(
                        Modifier
                            .fillMaxSize()
                            .pointerInput(s.id) { detectTapGestures(onTap = { paused = !paused }) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (paused) {
                            Icon(
                                Icons.Filled.PlayArrow,
                                contentDescription = "चलाएँ",
                                tint = Color.White,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x66000000))
                                    .padding(10.dp),
                            )
                        }
                    }
                }
                ReelOverlay(s, onShare = {
                    val send = Intent(Intent.ACTION_SEND)
                        .setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, s.title + "\n" + shortWatchUrl(s.id))
                    runCatching { context.startActivity(Intent.createChooser(send, null)) }
                }, onOpen = { openExternally(context, shortWatchUrl(s.id)) })
            }
        }

        // Top: back arrow and "Reels" label, like Instagram.
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.displayCutout)
                .background(Brush.verticalGradient(listOf(Color(0x80000000), Color.Transparent)))
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "वापस", tint = Color.White)
            }
            Text("बनारस Reels", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, style = shadowText)
        }
    }
}

private val shadowText = TextStyle(shadow = Shadow(Color(0xAA000000), blurRadius = 8f))

/** Bottom-left caption and right-side action column over the video. */
@Composable
private fun ReelOverlay(s: ShortVideo, onShare: () -> Unit, onOpen: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        // Soft dark fade at the bottom so the caption stays readable on bright videos.
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(220.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000))))
        )
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 14.dp, end = 76.dp, bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(BB.Saffron),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        s.channel.firstOrNull()?.uppercase() ?: "▶",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    s.channel,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = shadowText,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                s.title,
                color = Color.White,
                fontSize = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 19.sp,
                style = shadowText,
            )
            val meta = listOfNotNull(
                s.views.takeIf { it > 0 }?.let { compactViews(it) + " views" },
                timeAgo(s.publishedMillis).takeIf { it.isNotBlank() },
            ).joinToString(" • ")
            if (meta.isNotBlank()) {
                Text(meta, color = Color(0xDDFFFFFF), fontSize = 12.sp, style = shadowText, modifier = Modifier.padding(top = 4.dp))
            }
        }
        Column(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 8.dp, bottom = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            ReelAction(Icons.Filled.Share, "शेयर", onShare)
            ReelAction(Icons.Filled.PlayArrow, "YouTube", onOpen)
        }
    }
}

@Composable
private fun ReelAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(30.dp))
        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, style = shadowText)
    }
}

/**
 * Plays one video with YouTube's own embedded player (required by YouTube's terms), scaled to
 * fill the whole screen like a reel. The page gets a real https base URL so YouTube receives a
 * referrer; without one the embed refuses to play ("Error 153").
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTubeEmbed(videoId: String, paused: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val webView = remember(videoId) {
        WebView(context).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false // autoplay when swiped to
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
            loadDataWithBaseURL("https://prabhat-twr.github.io/", embedHtml(videoId), "text/html", "utf-8", null)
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
    // Pause/play through YouTube's iframe API (the page defines setPaused()).
    LaunchedEffect(webView, paused) {
        webView.evaluateJavascript("window.setPaused && setPaused($paused)", null)
    }
    AndroidView(factory = { webView }, modifier = modifier)
}

/**
 * Player page: the iframe is sized to cover the screen at 9:16 (cropping a little at the sides on
 * tall phones, as Reels does) and YouTube's control bar is turned off; tapping the video pauses it.
 */
internal fun embedHtml(videoId: String): String {
    val id = videoId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
    val src = "https://www.youtube.com/embed/$id?autoplay=1&playsinline=1&controls=0&rel=0&loop=1" +
        "&playlist=$id&modestbranding=1&iv_load_policy=3&fs=0&disablekb=1&enablejsapi=1" +
        "&origin=https://prabhat-twr.github.io"
    return """
        <!DOCTYPE html><html><head>
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <style>html,body{margin:0;width:100%;height:100%;background:transparent;overflow:hidden}
        iframe{position:fixed;left:0;top:0;width:100%;height:100%;border:0}</style>
        </head><body>
        <iframe id="p" src="$src" allow="autoplay; encrypted-media"
          referrerpolicy="strict-origin-when-cross-origin"></iframe>
        <script>
        // Cover the screen at 9:16. Sized in JS because the WebView can report a 0 height when
        // the page first loads, which made CSS vh units put the video in the top half only.
        var f=document.getElementById('p');
        function fit(){var w=window.innerWidth,h=window.innerHeight;if(!w||!h)return;
          var vw=Math.max(w,h*9/16),vh=Math.max(h,w*16/9);
          f.style.width=vw+'px';f.style.height=vh+'px';
          f.style.left=((w-vw)/2)+'px';f.style.top=((h-vh)/2)+'px';}
        window.addEventListener('resize',fit);fit();setTimeout(fit,300);setTimeout(fit,1200);
        function setPaused(p){document.getElementById('p').contentWindow.postMessage(
          JSON.stringify({event:'command',func:p?'pauseVideo':'playVideo',args:[]}),'*');}
        </script>
        </body></html>
    """.trimIndent()
}
