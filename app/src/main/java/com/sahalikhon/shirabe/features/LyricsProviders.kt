package com.sahalikhon.shirabe.features

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sahalikhon.shirabe.data.LyricsProviderId
import com.sahalikhon.shirabe.data.LyricsRepo

/**
 * Feature 15: multiple lyrics providers with user-reorderable
 * priority.
 *
 * The fetch chain itself lives in [LyricsRepo] (LRCLIB,
 * BetterLyrics, LyricsPlus, Paxsenix, Lyrics.ovh — see
 * [LyricsProviderId] for the live-verification notes). This file is
 * the persisted order plus the reorder UI.
 *
 * Persistence is the same SharedPreferences file/keys LyricsRepo
 * reads when it was constructed with a context, so either wiring
 * works:
 * - preferred: `LyricsRepo(dao, appContext)` in Repo.kt, then the
 *   saved order applies automatically; or
 * - explicit: pass `LyricsProviderPriorityStore(context).load()`
 *   as the `priority` argument of `lyricsRepo.lyrics(...)`.
 *
 * Already-cached lyrics keep being served after a reorder (the
 * cache does not record its provider); call
 * `lyrics(song, forceRefresh = true)` to refetch with the new order.
 */

class LyricsProviderPriorityStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        LyricsRepo.PROVIDER_PREFS,
        Context.MODE_PRIVATE,
    )

    fun load(): List<LyricsProviderId> =
        LyricsProviderId.parseOrder(prefs.getString(LyricsRepo.PROVIDER_ORDER_KEY, null))

    fun save(order: List<LyricsProviderId>) {
        prefs.edit()
            .putString(
                LyricsRepo.PROVIDER_ORDER_KEY,
                LyricsProviderId.encodeOrder(order),
            )
            .apply()
    }

    fun reset(): List<LyricsProviderId> {
        prefs.edit().remove(LyricsRepo.PROVIDER_ORDER_KEY).apply()
        return LyricsProviderId.DEFAULT_ORDER
    }
}

/**
 * Settings section: providers in priority order with up/down
 * buttons (accessible and dependency-free, unlike drag reorder).
 * Every move is persisted immediately; [onPriorityChanged] lets the
 * caller refetch the current song with the new order if it wants.
 */
@Composable
fun LyricsProviderPrioritySection(
    modifier: Modifier = Modifier,
    onPriorityChanged: (List<LyricsProviderId>) -> Unit = {},
) {
    val context = LocalContext.current
    val store = remember(context) { LyricsProviderPriorityStore(context) }
    var order by remember { mutableStateOf(store.load()) }

    fun applyOrder(newOrder: List<LyricsProviderId>) {
        order = newOrder
        store.save(newOrder)
        onPriorityChanged(newOrder)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Lyrics providers",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            TextButton(
                onClick = {
                    val defaults = store.reset()
                    order = defaults
                    onPriorityChanged(defaults)
                },
            ) { Text("Reset") }
        }
        Text(
            "Providers are tried top to bottom. The first synced " +
                "lyrics win; plain-text results are kept only as a " +
                "fallback. Changing the order refetches the " +
                "current song's lyrics right away.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        LyricsProviderPriorityList(
            order = order,
            onMove = { from, to -> applyOrder(order.moved(from, to)) },
        )
    }
}

/** Stateless reorder list, for callers that own the state. */
@Composable
fun LyricsProviderPriorityList(
    order: List<LyricsProviderId>,
    onMove: (fromIndex: Int, toIndex: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        order.forEachIndexed { index, provider ->
            Card(Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${index + 1}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Column(
                        Modifier
                            .weight(1f)
                            .padding(horizontal = 14.dp),
                    ) {
                        Text(
                            provider.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            provider.description +
                                if (provider.syncedCapable) "" else " · no sync",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        enabled = index > 0,
                        onClick = { onMove(index, index - 1) },
                    ) {
                        Icon(
                            Icons.Filled.KeyboardArrowUp,
                            contentDescription =
                                "Move ${provider.displayName} up",
                        )
                    }
                    IconButton(
                        enabled = index < order.lastIndex,
                        onClick = { onMove(index, index + 1) },
                    ) {
                        Icon(
                            Icons.Filled.KeyboardArrowDown,
                            contentDescription =
                                "Move ${provider.displayName} down",
                        )
                    }
                }
            }
        }
    }
}

private fun List<LyricsProviderId>.moved(
    from: Int,
    to: Int,
): List<LyricsProviderId> {
    if (from !in indices || to !in indices || from == to) return this
    return toMutableList().apply {
        val item = removeAt(from)
        add(to, item)
    }
}
