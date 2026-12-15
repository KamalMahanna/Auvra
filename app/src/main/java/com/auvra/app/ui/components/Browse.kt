package com.auvra.app.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun SearchField(query: String, placeholder: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()
            .background(colors.surfaceVariant, RoundedCornerShape(11.dp))
            .heightIn(min = 46.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Search, null, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = query, onValueChange = onChange, modifier = modifier.weight(1f),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
            singleLine = true, cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            decorationBox = { field ->
                Box {
                    if (query.isEmpty()) Text(placeholder, color = colors.onSurfaceVariant, maxLines = 1)
                    field()
                }
            }
        )
        if (query.isNotEmpty()) {
            IconButton({ onChange("") }, Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Cancel, "Clear search", tint = colors.onSurfaceVariant, modifier = Modifier.size(19.dp))
            }
        }
    }
}

@Composable
fun ShelfCard(name: String, subtitle: String?, image: String?, artist: Boolean, modifier: Modifier, click: () -> Unit) {
    val align = if (artist) TextAlign.Center else TextAlign.Start
    Column(modifier.pressScale(onClick = click)) {
        Artwork(image, Modifier.fillMaxWidth().aspectRatio(1f), if (artist) CircleShape else RoundedCornerShape(12.dp))
        Spacer(Modifier.height(9.dp))
        Text(name, Modifier.fillMaxWidth(), textAlign = align, style = MaterialTheme.typography.titleMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, Modifier.fillMaxWidth(), textAlign = align, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun LoadingRows(shelves: Boolean = false) {
    val pulse = rememberInfiniteTransition(label = "Loading")
    val alpha by pulse.animateFloat(.4f, 1f, infiniteRepeatable(tween(720), RepeatMode.Reverse), label = "Pulse")
    val block = Modifier.background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
    Column(Modifier.fillMaxSize().padding(16.dp).graphicsLayer { this.alpha = alpha },
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(if (shelves) 3 else 9) {
            if (shelves) {
                Box(Modifier.size(174.dp, 24.dp).then(block))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    repeat(3) { Box(Modifier.size(150.dp).then(block)) }
                }
                Spacer(Modifier.height(12.dp))
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(52.dp).then(block))
                    Spacer(Modifier.width(14.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Box(Modifier.size(165.dp, 15.dp).then(block))
                        Box(Modifier.size(100.dp, 12.dp).then(block))
                    }
                }
            }
        }
    }
}
