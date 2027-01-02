package app.bbmplay.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.*
import app.bbmplay.*
import app.bbmplay.data.*

/** Listen Together: start a party, share the code, hear the same song at the same moment. */
@Composable
fun PartyView() {
    val app = LocalApp.current
    val ui by app.party.ui.collectAsState()
    val data by app.library.data.collectAsState()
    val q by app.player.queue.collectAsState()
    val p = paint
    var name by remember { mutableStateOf(data.settings.partyName) }
    var code by remember { mutableStateOf("") }
    val tv = LocalForm.current == Form.Tv
    Rows(Modifier.fillMaxSize(), contentPadding = pads(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item { PageTop("Listen Together", sub = "Same song, same moment, up to 5 people") }
        if (tv) {
            item { Sorry("Listen Together is on the phone for now", Icons.Rounded.Group, null) }
        } else if (!ui.inParty) {
            item {
                Column(Modifier.padding(horizontal = side()).fillMaxWidth().pane(RoundedCornerShape(26.dp), 0.6f).padding(20.dp)) {
                    T("Your name", Type.item)
                    Spacer(Modifier.height(10.dp))
                    Field(name, "Name your friends will see", Modifier.fillMaxWidth(), icon = Icons.Rounded.Person, action = ImeAction.Done) { name = it.take(24) }
                    Spacer(Modifier.height(18.dp))
                    Pill("Start a party", Icons.Rounded.Group, filled = true, big = true, modifier = Modifier.fillMaxWidth()) { app.party.create(name) }
                    if (q.current != null) {
                        Spacer(Modifier.height(10.dp))
                        T("Your party starts with “${q.current!!.title}”.", Type.small, color = p.soft, lines = 2)
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = side()).fillMaxWidth().pane(RoundedCornerShape(26.dp), 0.6f).padding(20.dp)) {
                    T("Join a party", Type.item)
                    Spacer(Modifier.height(10.dp))
                    Field(code, "6-letter code", Modifier.fillMaxWidth(), icon = Icons.Rounded.Key, action = ImeAction.Done,
                        onDone = { if (code.length == 6) app.party.join(code, name) }) { code = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(6) }
                    Spacer(Modifier.height(18.dp))
                    Pill("Join", Icons.Rounded.PlayArrow, big = true, modifier = Modifier.fillMaxWidth()) {
                        if (code.length == 6) app.party.join(code, name) else app.say("Type the 6-letter code")
                    }
                }
            }
            ui.error?.let { e -> item { T(e, Type.body, Modifier.padding(horizontal = side()), p.accent, lines = 3) } }
            item { T("No account needed. Everyone streams the song on their own phone; only the timing is shared.", Type.small, Modifier.padding(horizontal = side()), p.soft, lines = 3) }
        } else {
            item {
                Column(Modifier.padding(horizontal = side()).fillMaxWidth().pane(RoundedCornerShape(26.dp), 0.8f).padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    T(if (ui.status == PartyStatus.Connecting) "CONNECTING" else "PARTY CODE", Type.tag, color = p.accent)
                    Spacer(Modifier.height(6.dp))
                    T(ui.code.ifBlank { "······" }, Type.title.copy(fontSize = 44.sp, letterSpacing = 6.sp, fontWeight = FontWeight.ExtraBold))
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Pill("Copy code", Icons.Rounded.Link) { app.platform.copy(ui.code); app.say("Code copied") }
                        Pill("Share", Icons.Rounded.IosShare) {
                            app.platform.share("Listen Together on Shirabe",
                                "Join my Shirabe party with code ${ui.code} — we will hear the same song at the same moment.")
                        }
                    }
                }
            }
            q.current?.let { t ->
                item {
                    Row(Modifier.padding(horizontal = side()).fillMaxWidth().pane(RoundedCornerShape(24.dp), 0.6f).padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Art(t.art, Modifier.size(58.dp), RoundedCornerShape(14.dp), 240)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            T("NOW PLAYING TOGETHER", Type.tag, color = p.accent)
                            T(t.title, Type.item, lines = 2)
                            T(t.artist, Type.small, color = p.soft)
                        }
                        Dancing(20.dp, p.accent)
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = side()).fillMaxWidth().pane(RoundedCornerShape(26.dp), 0.6f).padding(vertical = 8.dp)) {
                    T("Listening (${ui.members.size} of 5)", Type.item, Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
                    ui.members.forEach { m ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(42.dp).clip(CircleShape).background(p.accent.copy(if (m.connected) 0.18f else 0.07f)),
                                contentAlignment = Alignment.Center) {
                                T(m.name.take(1).uppercase(), Type.item, color = if (m.connected) p.accent else p.faint)
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                T(m.name + if (m.id == ui.you) " (you)" else "", Type.item, color = if (m.connected) p.text else p.faint)
                                T(when { m.host -> "Host"; m.connected -> "Listening"; else -> "Reconnecting…" }, Type.small, color = p.soft)
                            }
                            if (m.host) Tag("HOST")
                        }
                    }
                    if (ui.isHost) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).tap(RoundedCornerShape(16.dp), sink = 0.98f) { app.party.setHostOnly(!ui.hostOnly) }
                            .padding(horizontal = 10.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                T("Only I control", Type.item)
                                T("Friends can listen, but play, pause and song changes stay with you.", Type.small, color = p.soft, lines = 2)
                            }
                            Spacer(Modifier.width(14.dp)); Switch(ui.hostOnly)
                        }
                    } else if (ui.hostOnly) {
                        T("Only the host controls this party.", Type.small, Modifier.padding(horizontal = 20.dp, vertical = 10.dp), p.soft, lines = 2)
                    }
                }
            }
            item {
                Box(Modifier.padding(horizontal = side())) {
                    Pill("Leave party", Icons.Rounded.Logout, big = true, modifier = Modifier.fillMaxWidth()) { app.party.leave() }
                }
            }
        }
    }
}
