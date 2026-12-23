package com.vela.stream.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vela.stream.ui.SearchState
import com.vela.stream.ui.VelaViewModel
import com.vela.stream.ui.components.EmptyState
import com.vela.stream.ui.components.LoadingBox
import com.vela.stream.ui.components.MediaCard

@Composable
fun SearchScreen(vm: VelaViewModel, isTv: Boolean) {
    val container = vm.container
    val providers by container.providers.collectAsStateWithLifecycle()
    val parental by container.parental.state.collectAsStateWithLifecycle()
    val allowed = remember(providers, parental) { container.filterProviders(providers) }
    val focusManager = LocalFocusManager.current
    var query by remember { mutableStateOf(vm.searchQuery) }

    fun submit() {
        val q = query.trim()
        if (q.isNotEmpty()) {
            focusManager.clearFocus()
            vm.runSearch(q)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search movies & shows") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = ""; vm.clearSearch() }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.padding(horizontal = 4.dp))
            Button(onClick = { submit() }, enabled = query.isNotBlank()) { Text("Search") }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = vm.selectedSearchProviders.isEmpty(),
                onClick = { vm.selectedSearchProviders.clear() },
                label = { Text("All providers") }
            )
            allowed.forEach { p ->
                val selected = vm.selectedSearchProviders.contains(p.id)
                FilterChip(
                    selected = selected,
                    onClick = {
                        if (selected) vm.selectedSearchProviders.remove(p.id) else vm.selectedSearchProviders.add(p.id)
                    },
                    label = { Text(p.name) }
                )
            }
        }

        Box(Modifier.fillMaxSize()) {
            when (val state = vm.searchState) {
                is SearchState.Idle -> {
                    Column(Modifier.fillMaxSize().padding(16.dp)) {
                        if (vm.recentSearches.isNotEmpty()) {
                            Text("Recent searches", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                vm.recentSearches.forEach { recent ->
                                    FilterChip(
                                        selected = false,
                                        onClick = { query = recent; vm.runSearch(recent) },
                                        label = { Text(recent) }
                                    )
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                        if (allowed.isEmpty()) {
                            EmptyState(
                                title = "No providers enabled",
                                message = "Enable an extension or adjust parental controls to start searching."
                            )
                        } else {
                            EmptyState(
                                title = "Search across ${allowed.size} provider${if (allowed.size == 1) "" else "s"}",
                                message = "Type a movie or show name above. Results are filtered by your parental controls."
                            )
                        }
                    }
                }
                is SearchState.Loading -> LoadingBox(label = "Searching providers…")
                is SearchState.Results -> {
                    if (state.groups.isEmpty()) {
                        Column {
                            EmptyState(
                                title = "No results",
                                message = "Nothing matched \"${state.query}\" on the selected providers." +
                                    if (state.errors.isNotEmpty()) "\nSome providers failed:\n" + state.errors.joinToString("\n") else ""
                            )
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = if (isTv) 148.dp else 108.dp),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            state.groups.forEach { group ->
                                item(
                                    key = "hdr_${group.providerId}",
                                    span = { GridItemSpan(maxLineSpan) }
                                ) {
                                    Text(
                                        "${group.providerName}  ·  ${group.items.size}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(top = 8.dp)
                                    )
                                }
                                items(group.items, key = { "${group.providerId}|${it.key}" }) { item ->
                                    MediaCard(
                                        item = item,
                                        onClick = { vm.openDetail(item) },
                                        width = Dp.Unspecified,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                            if (state.errors.isNotEmpty()) {
                                item(key = "errors", span = { GridItemSpan(maxLineSpan) }) {
                                    Column(Modifier.padding(top = 10.dp)) {
                                        state.errors.forEach { err ->
                                            Text("⚠ $err", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
