package app.dhaal.ui

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Every sheet in Dhaal opens to its full height and closes with one Back or swipe. Material's
 * half-open state hid the last rows of a tall one, and Back only shrank it first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DhaalSheet(onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    ModalBottomSheet(onDismissRequest = onDismissRequest, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), content = content)

/** One of a few, side by side; the chosen one in the accent colour, so it can't be missed. */
@Composable
fun Segments(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        options.forEachIndexed { i, o ->
            SegmentedButton(
                selected = i == selected, onClick = { onSelect(i) }, shape = SegmentedButtonDefaults.itemShape(i, options.size), icon = {},
                colors = SegmentedButtonDefaults.colors(activeContainerColor = scheme.primary, activeContentColor = scheme.onPrimary),
                label = { Text(o, maxLines = 1) },
            )
        }
    }
}

/** How many icons with a word below fit side by side: with large text three, or "Downloads" would break in the middle. */
@Composable
fun iconsAcross(): Int = if (LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale < 300) 3 else 4
