package app.trackapp

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument

private const val EXTRA_JOURNEY = "journey"

/** The journey a tapped notification or widget row belongs to, until the home screen shows it. */
var journeyToOpen by mutableStateOf<Long?>(null)

/** Opens the app at one journey, or where it was if [trackerId] is 0. */
fun openApp(context: Context, trackerId: Long): PendingIntent = PendingIntent.getActivity(
    context, trackerId.toInt(),
    Intent(context, MainActivity::class.java).putExtra(EXTRA_JOURNEY, trackerId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) read(intent)
        setContent { TrackTheme { Surface { Locked { Nav() } } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        read(intent)
    }

    private fun read(intent: Intent) {
        intent.getLongExtra(EXTRA_JOURNEY, 0).takeIf { it > 0 }?.let { journeyToOpen = it }
    }
}

@Composable
private fun Nav() {
    val nav = rememberNavController()
    // Ignores the second of two fast taps, which would otherwise pop the garden and leave a blank screen.
    fun back() { if (nav.previousBackStackEntry != null) nav.popBackStack() }
    LaunchedEffect(journeyToOpen) { if (journeyToOpen != null) nav.popBackStack("garden", inclusive = false) }
    fun open(route: String) = nav.navigate(route) { launchSingleTop = true }
    fun id(name: String) = navArgument(name) { type = NavType.LongType }
    NavHost(
        nav, startDestination = "garden",
        enterTransition = { pageEnter }, exitTransition = { pageExit },
        popEnterTransition = { pageReturn }, popExitTransition = { pageLeave },
        // Without these the library swaps in its own shrinking card for swipes.
        predictivePopEnterTransition = { pageReturn }, predictivePopExitTransition = { pageLeave },
    ) {
        composable("garden") {
            GardenScreen(
                onCamera = { id, angle -> open("camera/$id/$angle") },
                onOpen = ::open,
            )
        }
        composable("album/{id}", listOf(id("id"))) { entry ->
            val trackerId = entry.arguments!!.getLong("id")
            AlbumScreen(trackerId, onBack = ::back, onPhoto = { photo, angle -> open("photo/$trackerId/$photo?angle=$angle") }, onCompare = { open("compare/$trackerId") })
        }
        composable("compare/{id}", listOf(id("id"))) { entry ->
            val trackerId = entry.arguments!!.getLong("id")
            CompareScreen(trackerId, ::back, onPhoto = { photo, angle -> open("photo/$trackerId/$photo?angle=$angle") })
        }
        composable("charts/{id}", listOf(id("id"))) { entry -> ChartsScreen(entry.arguments!!.getLong("id"), ::back) }
        composable("path/{id}", listOf(id("id"))) { entry ->
            PathScreen(entry.arguments!!.getLong("id"), onBack = ::back, onPreview = { open("preview") })
        }
        composable("log/{id}", listOf(id("id"))) { entry ->
            val trackerId = entry.arguments!!.getLong("id")
            LogScreen(trackerId, ::back, onHistory = { open("history/$trackerId") })
        }
        composable("history/{id}", listOf(id("id"))) { entry ->
            val trackerId = entry.arguments!!.getLong("id")
            HistoryScreen(trackerId, ::back, onPhoto = { open("photo/$trackerId/$it") }, onCharts = { open("charts/$trackerId") })
        }
        composable("edit/{id}?item={item}", listOf(id("id"), navArgument("item") { type = NavType.LongType; defaultValue = 0L })) { entry ->
            val trackerId = entry.arguments!!.getLong("id")
            EditScreen(trackerId, ::back, onBackup = { open("backup") }, onArrange = { open("arrange/$trackerId") }, openItem = entry.arguments!!.getLong("item"))
        }
        composable("arrange/{id}", listOf(id("id"))) { entry -> ArrangeScreen(entry.arguments!!.getLong("id"), ::back) }
        composable("preview") { PreviewScreen(::back) }
        composable("backup") { BackupScreen(::back) }
        composable("camera/{id}/{angle}", listOf(id("id"), id("angle"))) { entry ->
            CameraScreen(
                entry.arguments!!.getLong("id"),
                entry.arguments!!.getLong("angle"),
                onDone = ::back,
            )
        }
        composable("photo/{id}/{photo}?angle={angle}", listOf(id("id"), id("photo"), navArgument("angle") { type = NavType.LongType; defaultValue = 0L })) { entry ->
            PhotoScreen(entry.arguments!!.getLong("id"), entry.arguments!!.getLong("photo"), entry.arguments!!.getLong("angle"), onBack = ::back)
        }
    }
}
