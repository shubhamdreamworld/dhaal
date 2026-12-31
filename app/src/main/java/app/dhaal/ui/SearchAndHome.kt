package app.dhaal.ui

import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dhaal.browser.BrowserViewModel
import app.dhaal.browser.Suggestion
import app.dhaal.browser.SuggestionKind
import app.dhaal.data.HistoryEntity
import kotlinx.coroutines.delay


fun hostOf(url: String): String = runCatching { android.net.Uri.parse(url).host?.removePrefix("www.") }.getOrNull().orEmpty().ifEmpty { url }

private val tilePairs = listOf(
    Color(0xFF0E7C66) to Color(0xFF6FD9BD), Color(0xFF3949AB) to Color(0xFF8C9EFF), Color(0xFFC62828) to Color(0xFFFF8A80),
    Color(0xFF6A1B9A) to Color(0xFFCE93D8), Color(0xFFEF6C00) to Color(0xFFFFCC80), Color(0xFF00838F) to Color(0xFF80DEEA),
)
fun tileColors(seed: String) = tilePairs[(seed.hashCode() and 0x7fffffff) % tilePairs.size]

/** "en.m.wikipedia.org" → "wikipedia", "news.bbc.co.uk" → "bbc". */
fun siteName(host: String): String {
    val parts = host.split('.').filter { it.isNotEmpty() }
    if (parts.size < 2 || host.all { it.isDigit() || it == '.' || it == ':' }) return host
    val sld = setOf("co", "com", "org", "net", "gov", "ac", "edu")
    return if (parts.size >= 3 && parts[parts.size - 2] in sld) parts[parts.size - 3] else parts[parts.size - 2]
}

/** "en.m.wikipedia.org" → "wikipedia.org", "news.bbc.co.uk" → "bbc.co.uk". */
fun baseDomain(host: String): String {
    val parts = host.split('.').filter { it.isNotEmpty() }
    if (parts.size < 3 || host.all { it.isDigit() || it == '.' || it == ':' }) return host
    val sld = setOf("co", "com", "org", "net", "gov", "ac", "edu")
    val n = if (parts[parts.size - 2] in sld) 3 else 2
    return parts.takeLast(n).joinToString(".")
}
