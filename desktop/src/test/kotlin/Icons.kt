import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.*
import androidx.compose.ui.unit.Density
import app.bbmplay.ui.logo
import java.io.File
/** Draws the app's icon files: ICONS=folder. */
class Icons { @OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class) @org.junit.Test fun draw() { val to = File(System.getenv("ICONS") ?: return)
    for (n in listOf(16, 24, 32, 48, 64, 128, 256, 512)) { val s = ImageComposeScene(n, n, Density(1f)) { Canvas(Modifier.fillMaxSize()) { logo() } }; File(to, "$n.png").writeBytes(s.render().encodeToData()!!.bytes); s.close() } } }
