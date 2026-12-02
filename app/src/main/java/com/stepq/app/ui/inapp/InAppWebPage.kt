package com.stepq.app.ui.inapp

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.stepq.app.ui.components.StepqButton
import com.stepq.app.ui.theme.StepqColors
import com.stepq.app.ui.theme.StepqType

/**
 * A web page shown inside StepQ, with StepQ's own bar on top: the Privacy policy, Terms,
 * Grievance officer and anything they link to. stepq.in's legal pages load in their app
 * version (no site menu, footer or pop-ups, see [InAppLinks.inAppUrl]); an email link opens the
 * Help form instead of an email app. Back goes back a page, then closes.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun InAppWebPage(url: String, onClose: () -> Unit) {
    var title by remember(url) { mutableStateOf<String?>(null) }
    var progress by remember(url) { mutableIntStateOf(0) }
    var failed by remember(url) { mutableStateOf(false) }
    var canGoBack by remember(url) { mutableStateOf(false) }
    var web by remember(url) { mutableStateOf<WebView?>(null) }

    BackHandler {
        val w = web
        if (w != null && w.canGoBack() && !failed) w.goBack() else onClose()
    }

    Column(Modifier.fillMaxSize().background(StepqColors.White).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                val w = web
                if (w != null && w.canGoBack() && !failed) w.goBack() else onClose()
            }) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = StepqColors.Ink)
            }
            Text(
                title ?: "StepQ",
                style = StepqType.Heading,
                color = StepqColors.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (canGoBack) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Outlined.Close, contentDescription = "Close", tint = StepqColors.Ink)
                }
            }
        }
        if (progress in 1..99) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = StepqColors.Deep,
                trackColor = StepqColors.Mint,
            )
        } else {
            HorizontalDivider(color = StepqColors.Line)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.setSupportMultipleWindows(false)
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView, newProgress: Int) {
                                progress = newProgress
                            }

                            override fun onReceivedTitle(view: WebView, t: String?) {
                                InAppLinks.cleanTitle(t)?.let { title = it }
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val next = request.url.toString()
                                val scheme = request.url.scheme?.lowercase()
                                if (scheme != "http" && scheme != "https") {
                                    // mailto: opens the Help form; anything else (tel:, intent:) goes to the phone.
                                    InApp.openUri(view.context, next)
                                    return true
                                }
                                if (InAppLinks.isContactForm(next)) {
                                    InApp.openUri(view.context, next)
                                    return true
                                }
                                val mapped = InAppLinks.inAppUrl(next)
                                if (mapped != next) {
                                    view.loadUrl(mapped)
                                    return true
                                }
                                return false
                            }

                            override fun onPageStarted(view: WebView, u: String?, favicon: Bitmap?) {
                                failed = false
                            }

                            override fun onPageFinished(view: WebView, u: String?) {
                                canGoBack = view.canGoBack()
                            }

                            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                                if (!request.isForMainFrame) return
                                // The app version of a page isn't on the site yet: show the full page instead.
                                val site = InAppLinks.siteUrl(request.url.toString())
                                if (response.statusCode == 404 && site != null) view.loadUrl(site)
                            }

                            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                if (request.isForMainFrame) failed = true
                            }
                        }
                        loadUrl(InAppLinks.inAppUrl(url))
                        web = this
                    }
                },
                onRelease = { it.destroy() },
            )
            if (failed) {
                Column(
                    Modifier.fillMaxSize().background(StepqColors.White).padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("Couldn't open this page", style = StepqType.Heading, color = StepqColors.Ink, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Check your internet connection and try again.",
                        style = StepqType.Body, color = StepqColors.Muted, textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(24.dp))
                    StepqButton("Try again", {
                        failed = false
                        web?.reload()
                    })
                }
            }
        }
    }
}
