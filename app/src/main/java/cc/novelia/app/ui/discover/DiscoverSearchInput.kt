package cc.novelia.app.ui.discover

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import cc.novelia.app.ui.components.base.AppText as Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import cc.novelia.app.ui.components.base.MotionBasicTextField

@Composable
internal fun DiscoverSearchInput(state: TextFieldState, onSearch: () -> Unit, modifier: Modifier = Modifier) {
    MotionBasicTextField(state, modifier, MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
        MaterialTheme.colorScheme.primary, KeyboardOptions(imeAction = ImeAction.Search), { onSearch() }, TextFieldLineLimits.SingleLine
    ) { input, falling ->
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            input()
            if (state.text.isEmpty()) Text("书名、作者或链接", Modifier.drawWithContent { if (!falling()) drawContent() },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
