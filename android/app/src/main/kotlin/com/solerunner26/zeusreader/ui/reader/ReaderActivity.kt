package com.solerunner26.zeusreader.ui.reader

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.solerunner26.zeusreader.reader.crash.ReaderCrashGuard
import com.solerunner26.zeusreader.reader.prefs.AppTheme
import com.solerunner26.zeusreader.reader.prefs.ReaderPreferencesRepository
import com.solerunner26.zeusreader.ui.theme.AppUiConfigViewModel
import com.solerunner26.zeusreader.ui.theme.ReaderSurface
import com.solerunner26.zeusreader.ui.theme.ZeusReaderTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.system.exitProcess

/**
 * Isolated document reader host running in `android:process=":reader"`.
 * Native MuPDF / Readium / WebView crashes stay isolated from the Library process and record
 * diagnostics for safe recovery in [com.solerunner26.zeusreader.MainActivity].
 */
@AndroidEntryPoint
class ReaderActivity : FragmentActivity() {

    @Inject
    lateinit var preferencesRepository: ReaderPreferencesRepository

    private val epubViewModel: EpubReaderViewModel by viewModels()
    private val pdfViewModel: PdfReaderViewModel by viewModels()
    private val imageBookViewModel: ImageBookReaderViewModel by viewModels()
    private val uiConfigViewModel: AppUiConfigViewModel by viewModels()

    private val _volumeTurnEvents = MutableSharedFlow<Int>(extraBufferCapacity = 8)
    private val volumeTurnEvents = _volumeTurnEvents.asSharedFlow()
    private var volumeTurnEnabled: Boolean = false
    private var previousExceptionHandler: Thread.UncaughtExceptionHandler? = null
    private var installedExceptionHandler: Thread.UncaughtExceptionHandler? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(
            com.solerunner26.zeusreader.reader.prefs.AppLanguageManager.wrap(newBase)
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // v0.11: volume keys go back to controlling volume. Turn the old "on" setting off once;
        // readers can switch it back on in Appearance.
        val feelPrefs = getSharedPreferences("zeus_reader_feel", MODE_PRIVATE)
        if (!feelPrefs.getBoolean("volume_keys_reset_v011", false)) {
            feelPrefs.edit().putBoolean("volume_keys_reset_v011", true).apply()
            lifecycleScope.launch { preferencesRepository.update { it.copy(volumeKeyPageTurn = false) } }
        }

        lifecycleScope.launch {
            preferencesRepository.settings.collect { settings ->
                volumeTurnEnabled = settings.volumeKeyPageTurn
            }
        }

        val editionId = intent.getStringExtra(EXTRA_EDITION_ID).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Reader" }
        val format = intent.getStringExtra(EXTRA_FORMAT).orEmpty().uppercase()
        val localPath = intent.getStringExtra(EXTRA_LOCAL_PATH).orEmpty()

        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        previousExceptionHandler = previousHandler
        installedExceptionHandler = Thread.UncaughtExceptionHandler { thread, throwable ->
            ReaderCrashGuard.recordCrash(
                context = applicationContext,
                bookTitle = title,
                format = format,
                throwable = throwable
            )
            if (previousHandler != null && thread.name != "main") {
                previousHandler.uncaughtException(thread, throwable)
            } else {
                exitProcess(1)
            }
        }
        Thread.setDefaultUncaughtExceptionHandler(installedExceptionHandler)

        enableEdgeToEdge()
        setContent {
            val uiConfig by uiConfigViewModel.config.collectAsStateWithLifecycle()
            val effectiveHue by uiConfigViewModel.effectiveHue.collectAsStateWithLifecycle()
            val darkTheme = when (uiConfig.appTheme) {
                AppTheme.LIGHT -> false
                AppTheme.DARK -> true
                AppTheme.SYSTEM -> isSystemInDarkTheme()
            }
            ZeusReaderTheme(
                hue = effectiveHue,
                darkTheme = darkTheme,
                pureBlackOled = uiConfig.readerSurface == ReaderSurface.OLED,
                animateHue = uiConfig.masterAnimations && uiConfig.readerSurface != ReaderSurface.EINK
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    when {
                        format == "EPUB" -> {
                            EpubReaderScreen(
                                editionId = editionId,
                                title = title,
                                localPath = localPath,
                                activity = this,
                                viewModel = epubViewModel,
                                volumeTurnEvents = volumeTurnEvents,
                                onBack = { finish() }
                            )
                        }

                        format == "HTML" || format == "HTM" -> {
                            HtmlReaderScreen(
                                title = title,
                                localPath = localPath,
                                preferencesRepository = preferencesRepository,
                                onBack = { finish() }
                            )
                        }

                        format == "IMAGE_BOOK" || format in setOf("JPG", "JPEG", "PNG") -> {
                            ImageBookReaderScreen(
                                editionId = editionId,
                                title = title,
                                viewModel = imageBookViewModel,
                                onBack = { finish() }
                            )
                        }

                        else -> {
                            PdfReaderScreen(
                                editionId = editionId,
                                title = title,
                                localPath = localPath,
                                viewModel = pdfViewModel,
                                volumeTurnEvents = volumeTurnEvents,
                                onBack = { finish() }
                            )
                        }
                    }
                }
            }
        }
    }

    private var resumedAtMs: Long = 0L

    override fun onDestroy() {
        // Do not leak the reader-process crash handler beyond this activity.
        if (Thread.getDefaultUncaughtExceptionHandler() == installedExceptionHandler) {
            Thread.setDefaultUncaughtExceptionHandler(previousExceptionHandler)
        }
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        resumedAtMs = android.os.SystemClock.elapsedRealtime()
    }

    override fun onPause() {
        val elapsed = (android.os.SystemClock.elapsedRealtime() - resumedAtMs) / 1000L
        if (resumedAtMs > 0L && elapsed in 5L..(6 * 3600L)) {
            com.solerunner26.zeusreader.ui.stats.ReadingTimeStore.addSeconds(applicationContext, elapsed)
        }
        resumedAtMs = 0L
        super.onPause()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (volumeTurnEnabled) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    _volumeTurnEvents.tryEmit(1)
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    _volumeTurnEvents.tryEmit(-1)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        // Consume the matching key-up too, otherwise Android still changes the
        // volume (and can show the volume HUD) after a volume-key page turn.
        if (volumeTurnEnabled &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP)
        ) {
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    companion object {
        const val EXTRA_EDITION_ID = "extra_edition_id"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_FORMAT = "extra_format"
        const val EXTRA_LOCAL_PATH = "extra_local_path"

        fun createIntent(
            context: Context,
            editionId: String,
            title: String,
            format: String,
            localPath: String?
        ): Intent = Intent(context, ReaderActivity::class.java).apply {
            putExtra(EXTRA_EDITION_ID, editionId)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_FORMAT, format)
            putExtra(EXTRA_LOCAL_PATH, localPath.orEmpty())
        }
    }
}
