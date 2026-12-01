package com.khayom1.missminutes.ui

import android.graphics.Color as AndroidColor
import android.view.View
import android.webkit.WebView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Original animated SVG identity renderer. The SVG is bundled in assets and rendered without
 * JavaScript, file access, content access or network requests.
 */
@Composable
internal fun MissMinutesAvatar(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val svgMarkup = remember(context) {
        runCatching {
            context.assets.open("miss_minutes_avatar.svg").bufferedReader().use { it.readText() }
        }.getOrElse {
            FALLBACK_AVATAR_SVG
        }
    }
    val html = remember(svgMarkup) {
        """
        <!doctype html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1">
          <style>
            html, body { width:100%; height:100%; margin:0; padding:0; overflow:hidden; background:transparent; }
            body { display:flex; align-items:center; justify-content:center; }
            svg { display:block; width:100%; height:100%; }
          </style>
        </head>
        <body>$svgMarkup</body>
        </html>
        """.trimIndent()
    }

    Box(
        modifier = modifier
            .clip(CircleShape)
            .semantics { contentDescription = "Miss Minutes original animated energy mark" }
            .testTag("miss_minutes_avatar")
    ) {
        // AndroidView invokes factory on the UI thread. Constructing WebView in
        // remember() can run without a Looper during Compose test/recomposition.
        AndroidView(
            factory = { viewContext ->
                WebView(viewContext).apply {
                    setBackgroundColor(AndroidColor.TRANSPARENT)
                    isVerticalScrollBarEnabled = false
                    isHorizontalScrollBarEnabled = false
                    overScrollMode = View.OVER_SCROLL_NEVER
                    isFocusable = false
                    isClickable = false
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    settings.javaScriptEnabled = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.domStorageEnabled = false
                    settings.blockNetworkLoads = true
                    loadDataWithBaseURL("about:blank", html, "text/html", "UTF-8", null)
                }
            },
            modifier = Modifier.fillMaxSize(),
            onRelease = { webView ->
                webView.stopLoading()
                webView.destroy()
            }
        )
    }
}

private const val FALLBACK_AVATAR_SVG = """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256">
  <defs>
    <radialGradient id="fallbackField"><stop stop-color="#34383d" stop-opacity=".9"/><stop offset="1" stop-color="#080a0d" stop-opacity="0"/></radialGradient>
    <linearGradient id="fallbackSilk" x1="0" y1="0" x2="1" y2="1"><stop stop-color="#fff"/><stop offset=".5" stop-color="#aeb8c0"/><stop offset="1" stop-color="#fff"/></linearGradient>
  </defs>
  <circle cx="128" cy="128" r="122" fill="url(#fallbackField)"/>
  <g fill="none" stroke="url(#fallbackSilk)" stroke-linecap="round">
    <path d="M24 132C37 68 86 25 137 29s94 42 98 93-41 102-96 107S35 201 24 132Z" stroke-width="3"/>
    <path d="M13 147C50 204 102 225 155 207s83-65 88-111M35 70C79 12 164 9 213 66s35 129-20 164" stroke-width="1.7" opacity=".8"/>
    <path d="M46 190C24 136 52 72 104 50s105 4 122 55-17 108-72 126-91-7-108-41" stroke-width="2.2" opacity=".75"/>
    <path d="M128 65c25 25 49 31 48 61-1 26-25 48-48 66-23-18-47-40-48-66-1-30 23-36 48-61Z" stroke-width="1.8" opacity=".9"/>
    <path d="M128 88c17 20 27 29 27 42s-12 26-27 39c-15-13-27-26-27-39s10-22 27-42Z" stroke-width="2.2"/>
  </g>
  <circle cx="128" cy="128" r="12" fill="#f7f9fa" opacity=".12"/>
  <g fill="#fff"><circle cx="48" cy="75" r="2"/><circle cx="207" cy="66" r="1.6"/><circle cx="218" cy="174" r="1.8"/><circle cx="58" cy="190" r="1.4"/></g>
</svg>
"""
