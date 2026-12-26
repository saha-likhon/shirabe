package app.bbmplay
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import coil3.compose.AsyncImage
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
@Composable fun App() { Text("BBM-play", Modifier.hazeSource(HazeState())); Icon(Icons.Rounded.PlayArrow, null); AsyncImage("https://x", null) }
