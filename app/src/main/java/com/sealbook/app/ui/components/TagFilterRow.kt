package com.sealbook.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sealbook.app.ui.theme.Space

/** The tags in use, under a list's search field, to narrow the list to one of them. */
@Composable
fun TagFilterRow(tags: List<String>, selected: String?, onSelect: (String) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = Space.Lg),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(bottom = Space.Sm),
    ) {
        items(tags, key = { it }) { tag ->
            SbChip(text = "#$tag", selected = tag.equals(selected, ignoreCase = true), onClick = { onSelect(tag) })
        }
    }
}
