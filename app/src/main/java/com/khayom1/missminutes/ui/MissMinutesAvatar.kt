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
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 240 240">
  <circle cx="120" cy="120" r="104" fill="#f28b32"/>
  <circle cx="120" cy="120" r="82" fill="#ffd18a" stroke="#fff0cf" stroke-width="7"/>
  <circle cx="91" cy="104" r="9" fill="#4e2415"/>
  <circle cx="149" cy="104" r="9" fill="#4e2415"/>
  <path d="M91 151 Q120 174 149 151" fill="none" stroke="#4e2415" stroke-width="7" stroke-linecap="round"/>
</svg>
"""
