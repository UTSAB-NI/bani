package app.trackapp

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

/** Opens when a widget is added, to ask which journey it shows. */
class WidgetSetup : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widget = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget)
        setResult(RESULT_CANCELED, result) // going back adds nothing
        if (widget == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()
        enableEdgeToEdge()

        fun done(journey: Long?) {
            if (journey != null) Widget.choose(this, widget, journey)
            app.scope.launch { Widget.refresh(app) }
            setResult(RESULT_OK, result)
            finish()
        }
        setContent {
            TrackTheme {
                Surface(Modifier.fillMaxSize()) {
                    val journeys by app.trackers.collectAsStateWithLifecycle()
                    val list = journeys ?: return@Surface
                    LaunchedEffect(list) { if (list.size < 2) done(list.firstOrNull()?.id) } // nothing to choose
                    if (list.size > 1) Column(
                        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(16.dp),
                    ) {
                        Text("Which journey?", style = MaterialTheme.typography.headlineSmall)
                        Text("Each widget shows one. Add another widget for the next.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        list.forEach { GameButton(it.name, { done(it.id) }, Modifier.fillMaxWidth()) }
                    }
                }
            }
        }
    }
}
