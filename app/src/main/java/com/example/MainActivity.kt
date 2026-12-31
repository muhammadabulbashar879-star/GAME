package com.example

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import com.example.ui.theme.MyApplicationTheme
import java.util.Locale

private const val PREFS_NAME = "dhaka_dash_prefs"
private const val KEY_SAVE_JSON = "game_state_v1"
private const val GAME_ASSET_URL = "file:///android_asset/delivery_game.html"

/**
 * JavaScript bridge exposing persistent SharedPreferences storage, tactile
 * haptic feedback, and spoken emergency alerts to the Three.js 3D simulator.
 */
class DeliveryGameBridge(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private var ttsReady = false
    private var tts: TextToSpeech? = null

    init {
        try {
            tts = TextToSpeech(context) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    tts?.language = Locale.US
                    ttsReady = true
                }
            }
        } catch (_: Exception) {
            ttsReady = false
        }
    }

    @JavascriptInterface
    fun loadState(): String {
        return prefs.getString(KEY_SAVE_JSON, "") ?: ""
    }

    @JavascriptInterface
    fun saveState(json: String) {
        if (json.length <= 16_384) {
            prefs.edit().putString(KEY_SAVE_JSON, json).apply()
        }
    }

    @JavascriptInterface
    fun speakAlert(text: String, pitch: Float, rate: Float) {
        if (!ttsReady || text.isBlank()) return
        try {
            tts?.setPitch(pitch.coerceIn(0.6f, 1.8f))
            tts?.setSpeechRate(rate.coerceIn(0.6f, 1.8f))
            tts?.speak(text.take(120), TextToSpeech.QUEUE_FLUSH, null, "dhaka_dash_alert")
        } catch (_: Exception) {
            // Safe fallback if TTS service is unavailable
        }
    }

    fun release() {
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {}
        tts = null
        ttsReady = false
    }

    @JavascriptInterface
    fun haptic(type: String) {
        val vibrator = getVibrator() ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = when (type) {
                    "deliver" -> VibrationEffect.createWaveform(longArrayOf(0, 40, 45, 85), -1)
                    "ring" -> VibrationEffect.createWaveform(longArrayOf(0, 55, 50, 55), -1)
                    "pickup" -> VibrationEffect.createOneShot(45, VibrationEffect.DEFAULT_AMPLITUDE)
                    "bump" -> VibrationEffect.createOneShot(95, VibrationEffect.DEFAULT_AMPLITUDE)
                    else -> VibrationEffect.createOneShot(18, VibrationEffect.DEFAULT_AMPLITUDE)
                }
                vibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                val ms = when (type) {
                    "deliver" -> 110L
                    "bump" -> 95L
                    "pickup" -> 45L
                    else -> 18L
                }
                @Suppress("DEPRECATION")
                vibrator.vibrate(ms)
            }
        } catch (_: Exception) {
            // Device may lack vibration motor or permission on some emulators
        }
    }

    private fun getVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            MyApplicationTheme {
                DeliveryGameScreen(activity = this)
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DeliveryGameScreen(activity: ComponentActivity) {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val safeInsets = WindowInsets.safeDrawing

    val topDp = with(density) { safeInsets.getTop(density).toDp().value.toInt() }
    val bottomDp = with(density) { safeInsets.getBottom(density).toDp().value.toInt() }
    val leftDp = with(density) { safeInsets.getLeft(density, layoutDirection).toDp().value.toInt() }
    val rightDp = with(density) { safeInsets.getRight(density, layoutDirection).toDp().value.toInt() }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pageLoaded by remember { mutableStateOf(false) }

    // Push live Android WindowInsets into CSS variables so HUD clears notches and gesture bars
    LaunchedEffect(webViewRef, pageLoaded, topDp, rightDp, bottomDp, leftDp) {
        if (pageLoaded) {
            webViewRef?.evaluateJavascript(
                "window.__applySafeInsets && window.__applySafeInsets($topDp, $rightDp, $bottomDp, $leftDp);",
                null
            )
        }
    }

    // Delegate back presses to close phone overlay or toggle pause before exiting
    BackHandler(enabled = true) {
        val wv = webViewRef
        if (wv == null) {
            activity.finish()
        } else {
            wv.evaluateJavascript("window.__handleBackPress ? window.__handleBackPress() : false;") { result ->
                if (result != "true") {
                    activity.finish()
                }
            }
        }
    }

    val bridge = remember(activity) { DeliveryGameBridge(activity.applicationContext) }

    DisposableEffect(Unit) {
        onDispose {
            bridge.release()
            webViewRef?.apply {
                stopLoading()
                removeJavascriptInterface("AndroidBridge")
                destroy()
            }
            webViewRef = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .testTag("delivery_game_webview"),
            factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(Color.parseColor("#0B1322"))
                    setLayerType(View.LAYER_TYPE_HARDWARE, null)
                    isVerticalScrollBarEnabled = false
                    isHorizontalScrollBarEnabled = false
                    overScrollMode = View.OVER_SCROLL_NEVER

                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = true
                        allowContentAccess = true
                        loadWithOverviewMode = true
                        useWideViewPort = true
                        mediaPlaybackRequiresUserGesture = false
                        cacheMode = WebSettings.LOAD_DEFAULT
                        setSupportZoom(false)
                        builtInZoomControls = false
                        displayZoomControls = false
                    }

                    addJavascriptInterface(bridge, "AndroidBridge")

                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            pageLoaded = true
                            view?.evaluateJavascript(
                                "window.__applySafeInsets && window.__applySafeInsets($topDp, $rightDp, $bottomDp, $leftDp);",
                                null
                            )
                        }
                    }

                    loadUrl(GAME_ASSET_URL)
                    webViewRef = this
                }
            },
            onRelease = { view ->
                view.stopLoading()
            }
        )
    }
}
