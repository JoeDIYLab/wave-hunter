package com.joesdiylab.wavehunter

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val model: ScannerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            ScannerTheme {
                ScannerScreen(
                    state = state,
                    onConnect = model::connect,
                    onStart = model::start,
                    onStop = model::stop,
                    onTab = model::selectTab,
                    onFilter = model::setFilter,
                    onDismissNotice = model::dismissNotice,
                    onSaveBaseline = model::saveBaseline,
                    onClearBaseline = model::clearBaseline,
                    onChangesOnly = model::setChangesOnly,
                    onCopycatsOnly = model::setCopycatsOnly,
                    onExport = ::exportCsv,
                    onChannel = model::setChannel,
                )
            }
        }
    }

    /** Write the current scan to a CSV in the cache and hand it to the share sheet. */
    private fun exportCsv(kind: ScanKind) {
        try {
            val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
            val dir = File(cacheDir, "exports").apply { mkdirs() }
            val file = File(dir, csvFileName(kind, stamp))
            file.writeText(model.state.value.exportCsv(kind))
            val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Export scan"))
        } catch (_: Exception) {
            Toast.makeText(this, "Could not export the scan", Toast.LENGTH_SHORT).show()
        }
    }

    // Runs when the app opens and when a board is plugged in.
    override fun onStart() {
        super.onStart()
        model.connect()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        model.connect()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) model.onAppHidden()
    }
}
