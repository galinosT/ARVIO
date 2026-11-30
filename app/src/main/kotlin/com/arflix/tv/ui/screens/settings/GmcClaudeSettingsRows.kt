package com.arflix.tv.ui.screens.settings

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.arflix.tv.ui.components.MobileSettingsRow
import com.arflix.tv.ui.components.SettingsRow
import com.arflix.tv.ui.components.SettingsToggleRow
import com.arflix.tv.ui.screens.player.subtitles.GmcClaudePrefs
import com.arflix.tv.ui.screens.player.subtitles.GmcSyncStats
import com.arflix.tv.ui.theme.ArflixTypography
import com.arflix.tv.ui.theme.BackgroundElevated
import com.arflix.tv.ui.theme.Pink
import com.arflix.tv.ui.theme.TextPrimary
import com.arflix.tv.ui.theme.TextSecondary

/*
 * GMC personal build: "Claude Haiku" switch and key, in the AI subtitles section. Both live only
 * on this device (GmcClaudePrefs) and carried by the account sync (gmcClaude* fields).
 */

/** TV settings row indices, after the existing ones (0–54). */
internal val GMC_CLAUDE_ROWS = listOf(160, 161, 162, 169, 163)

/** GMC: the settings export / import row sits last in Settings → Accounts, at this focus index. */
internal const val GMC_ACCOUNTS_EXPORT_INDEX = 22

/** In Settings → Interface, after the Netflix-style Home switch. */
internal val GMC_HOME_ROWS = listOf(170, 171, 172, 165, 166, 167, 168)

private const val TITLE_EFFECTS = "Εφέ εμφάνισης (GMC)"
private const val DESC_EFFECTS =
    "Πλήρη: σκιές, λάμψη και ομαλές μεταβάσεις στο φόντο. Ελαφριά: η ίδια εμφάνιση χωρίς τα βαριά εφέ, για αδύναμα κουτιά. Αυτόματα: ανάλογα με τη μνήμη του κουτιού. Μόνο σε αυτή τη συσκευή."

private const val TITLE_PERF = "Debug απόδοσης (GMC Test)"
private const val DESC_PERF =
    "Μετρά κάθε καρέ και κάθε κίνηση στην αρχική και τα στέλνει στον server μνήμης. Δείχνει μικρή ένδειξη κάτω δεξιά. Μόνο για διερεύνηση."
private const val TITLE_EXPERIMENT = "Πείραμα απόδοσης (GMC Test)"
private const val DESC_EXPERIMENT =
    "Κλείνει ένα εφέ κάθε φορά (φόντο, σκιές, γυαλί, fade εικόνων ή όλα), για σύγκριση με το Debug απόδοσης. Μόνο σε αυτή τη συσκευή."

private const val TITLE_SNAPPY = "Γρήγορες κινήσεις στην αρχική (GMC)"
private const val DESC_SNAPPY =
    "Netflix layout: πιο σύντομα και πιο άμεσα animations, και χωρίς animation όσο κρατάς πατημένο το βελάκι."

private const val TITLE_CALENDAR = "Ημερολόγιο στη Βιβλιοθήκη (GMC)"
private const val DESC_CALENDAR = "Δείχνει την καρτέλα Calendar στη Βιβλιοθήκη. Μόνο σε αυτή τη συσκευή."
private const val TITLE_NO_ANIME = "Χωρίς anime (GMC)"
private const val DESC_NO_ANIME = "Κρύβει τα anime από την αρχική, τους φακέλους, την αναζήτηση και τα «παρόμοια». Δεν πειράζει το Continue Watching και τη Βιβλιοθήκη. Ισχύει από την επόμενη επανεκκίνηση της εφαρμογής."
private const val TITLE_SERVERS = "Homeserver στη Βιβλιοθήκη (GMC)"
private const val DESC_SERVERS = "Δείχνει την καρτέλα Homeserver στη Βιβλιοθήκη. Μόνο σε αυτή τη συσκευή."

private const val TITLE_SWITCH = "Claude Haiku (GMC)"
private const val DESC_SWITCH =
    "Μετάφραση AI υποτίτλων με Claude Haiku αντί για το παραπάνω μοντέλο. Μόνο σε αυτή τη συσκευή."
private const val TITLE_KEY = "Κλειδί Claude (GMC)"
private const val DESC_KEY = "Anthropic API key (sk-ant-…). Συγχρονίζεται με τον λογαριασμό σου (και από το dashboard)."

// Bumped on every write so the rows re-read the device-local preferences.
private var revision by mutableStateOf(0)
private var showKeyDialog by mutableStateOf(false)
private var showStatsDialog by mutableStateOf(false)

private const val TITLE_DEBUG = "Debug συγχρονισμού"
private const val DESC_DEBUG = "Στέλνει στον server μνήμης όλη τη διαδρομή του συγχρονισμού κάθε τίτλου και κάθε χειροκίνητη διόρθωση (AI, άλλος υπότιτλος, καθυστέρηση). Μόνο για διερεύνηση προβλημάτων."
private const val TITLE_STATS = "Στατιστικά συγχρονισμού (GMC)"
private const val DESC_STATS = "Πόσες φορές μπήκε μετάφραση AI με τους κανόνες του GMC και πόσες θα έμπαινε στο αρχικό ARVIO."

internal fun gmcToast(context: Context, text: String) {
    Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
}

/** Handles OK/click on one of [GMC_CLAUDE_ROWS]. */
internal fun onGmcClaudeRowClick(context: Context, index: Int) {
    when (index) {
        160 -> {
            val enable = !GmcClaudePrefs.isEnabled(context)
            if (enable && !GmcClaudePrefs.looksLikeKey(GmcClaudePrefs.apiKey(context))) {
                gmcToast(context, "Βάλε πρώτα κλειδί Claude")
                showKeyDialog = true
                return
            }
            GmcClaudePrefs.setEnabled(context, enable)
            gmcSettingChanged(context)
            revision++
        }
        161 -> showKeyDialog = true
        162 -> showStatsDialog = true
        169 -> {
            val debug = com.arflix.tv.ui.screens.player.subtitles.GmcSyncDebug
            val on = !debug.isOn(context)
            if (on && com.arflix.tv.ui.screens.player.subtitles.GmcSubtitleMemory.config(context) == null) {
                gmcToast(context, "Χρειάζεται ο server μνήμης υποτίτλων (διεύθυνση και κλειδί)")
                return
            }
            debug.setOn(context, on)
            revision++
        }
        163, 164 -> onGmcExtraRowClick(index)
        170 -> {
            com.arflix.tv.ui.components.GmcLook.cycle(context)
            revision++
        }
        171 -> {
            val perf = com.arflix.tv.util.GmcPerf
            perf.load(context)
            val on = !perf.enabled
            if (on && com.arflix.tv.ui.screens.player.subtitles.GmcSubtitleMemory.config(context) == null) {
                gmcToast(context, "Χρειάζεται ο server μνήμης υποτίτλων (διεύθυνση και κλειδί)")
                return
            }
            perf.setEnabled(context, on)
            val activity = context.findGmcActivity()
            if (activity != null) {
                if (on) perf.attach(activity) else perf.detach()
            }
            revision++
        }
        172 -> {
            com.arflix.tv.util.GmcPerf.cycleExperiment(context)
            revision++
        }
        165 -> {
            com.arflix.tv.ui.screens.home.GmcHomeMotion.setEnabled(
                context, !com.arflix.tv.ui.screens.home.GmcHomeMotion.isEnabled(context)
            )
            revision++
        }
        166 -> {
            val prefs = com.arflix.tv.ui.screens.watchlist.GmcLibraryPrefs
            prefs.load(context)
            prefs.setShowCalendar(context, !prefs.showCalendar)
            revision++
        }
        168 -> {
            com.arflix.tv.data.gmc.GmcNoAnime.setEnabled(context, !com.arflix.tv.data.gmc.GmcNoAnime.isEnabled(context))
            revision++
        }
        167 -> {
            val prefs = com.arflix.tv.ui.screens.watchlist.GmcLibraryPrefs
            prefs.load(context)
            prefs.setShowServers(context, !prefs.showServers)
            revision++
        }
    }
    // These GMC switches ride the account sync too.
    if (index in 165..168) gmcSettingChanged(context)
}

private fun maskKey(key: String): String =
    if (key.isBlank()) "Δεν έχει οριστεί" else "Claude · …" + key.takeLast(4)

@Composable
private fun GmcClaudeKeyDialogHost() {
    if (!showKeyDialog) return
    val context = LocalContext.current
    GmcClaudeKeyDialog(
        currentKey = remember(revision) { GmcClaudePrefs.apiKey(context) },
        onSave = { key ->
            val trimmed = key.trim()
            if (trimmed.isNotEmpty() && !GmcClaudePrefs.looksLikeKey(trimmed)) {
                gmcToast(context, "Το κλειδί Claude ξεκινά με sk-ant-")
                return@GmcClaudeKeyDialog
            }
            GmcClaudePrefs.setApiKey(context, trimmed)
            if (trimmed.isEmpty()) GmcClaudePrefs.setEnabled(context, false)
            gmcSettingChanged(context)
            revision++
            showKeyDialog = false
            gmcToast(context, if (trimmed.isEmpty()) "Το κλειδί Claude διαγράφηκε" else "Το κλειδί Claude αποθηκεύτηκε")
        },
        onDismiss = { showKeyDialog = false },
    )
}

/** One TV row for [index] in [GMC_CLAUDE_ROWS]. */
@Composable
internal fun GmcClaudeTvRow(index: Int, isFocused: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val enabled = remember(revision) { GmcClaudePrefs.isEnabled(context) }
    val key = remember(revision) { GmcClaudePrefs.apiKey(context) }
    when (index) {
        160 -> SettingsToggleRow(
            title = TITLE_SWITCH,
            subtitle = DESC_SWITCH,
            isEnabled = enabled,
            isFocused = isFocused,
            onToggle = { onGmcClaudeRowClick(context, 160) },
            modifier = modifier,
        )
        162 -> {
            SettingsRow(
                icon = Icons.Default.QueryStats,
                title = TITLE_STATS,
                subtitle = DESC_STATS,
                value = statsSummary(remember(revision) { GmcSyncStats.snapshot(context) }),
                isFocused = isFocused,
                onClick = { onGmcClaudeRowClick(context, 162) },
                modifier = modifier,
            )
            GmcStatsDialogHost()
        }
        169 -> SettingsToggleRow(
            title = TITLE_DEBUG,
            subtitle = DESC_DEBUG,
            isEnabled = remember(revision) { com.arflix.tv.ui.screens.player.subtitles.GmcSyncDebug.isOn(context) },
            isFocused = isFocused,
            onToggle = { onGmcClaudeRowClick(context, 169) },
            modifier = modifier,
        )
        163, 164 -> GmcExtraTvRow(index, isFocused, modifier)
        170 -> SettingsRow(
            icon = Icons.Default.AutoAwesome,
            title = TITLE_EFFECTS,
            subtitle = DESC_EFFECTS,
            value = remember(revision, com.arflix.tv.ui.components.GmcLook.mode) {
                com.arflix.tv.ui.components.GmcLook.summary(context)
            },
            isFocused = isFocused,
            onClick = { onGmcClaudeRowClick(context, 170) },
            modifier = modifier,
        )
        171 -> SettingsToggleRow(
            title = TITLE_PERF,
            subtitle = DESC_PERF,
            isEnabled = remember(revision) {
                com.arflix.tv.util.GmcPerf.load(context)
                com.arflix.tv.util.GmcPerf.enabled
            },
            isFocused = isFocused,
            onToggle = { onGmcClaudeRowClick(context, 171) },
            modifier = modifier,
        )
        172 -> SettingsRow(
            icon = Icons.Default.AutoAwesome,
            title = TITLE_EXPERIMENT,
            subtitle = DESC_EXPERIMENT,
            value = remember(revision, com.arflix.tv.util.GmcPerf.experiment) {
                com.arflix.tv.util.GmcPerf.load(context)
                com.arflix.tv.util.GmcPerf.experiment.label
            },
            isFocused = isFocused,
            onClick = { onGmcClaudeRowClick(context, 172) },
            modifier = modifier,
        )
        165 -> SettingsToggleRow(
            title = TITLE_SNAPPY,
            subtitle = DESC_SNAPPY,
            isEnabled = remember(revision) { com.arflix.tv.ui.screens.home.GmcHomeMotion.isEnabled(context) },
            isFocused = isFocused,
            onToggle = { onGmcClaudeRowClick(context, 165) },
            modifier = modifier,
        )
        166 -> SettingsToggleRow(
            title = TITLE_CALENDAR,
            subtitle = DESC_CALENDAR,
            isEnabled = remember(revision) {
                com.arflix.tv.ui.screens.watchlist.GmcLibraryPrefs.load(context)
                com.arflix.tv.ui.screens.watchlist.GmcLibraryPrefs.showCalendar
            },
            isFocused = isFocused,
            onToggle = { onGmcClaudeRowClick(context, 166) },
            modifier = modifier,
        )
        168 -> SettingsToggleRow(
            title = TITLE_NO_ANIME,
            subtitle = DESC_NO_ANIME,
            isEnabled = remember(revision) { com.arflix.tv.data.gmc.GmcNoAnime.isEnabled(context) },
            isFocused = isFocused,
            onToggle = { onGmcClaudeRowClick(context, 168) },
            modifier = modifier,
        )
        167 -> SettingsToggleRow(
            title = TITLE_SERVERS,
            subtitle = DESC_SERVERS,
            isEnabled = remember(revision) {
                com.arflix.tv.ui.screens.watchlist.GmcLibraryPrefs.load(context)
                com.arflix.tv.ui.screens.watchlist.GmcLibraryPrefs.showServers
            },
            isFocused = isFocused,
            onToggle = { onGmcClaudeRowClick(context, 167) },
            modifier = modifier,
        )
        161 -> {
            SettingsRow(
                icon = Icons.Default.VpnKey,
                title = TITLE_KEY,
                subtitle = DESC_KEY,
                value = maskKey(key),
                isFocused = isFocused,
                onClick = { onGmcClaudeRowClick(context, 161) },
                modifier = if (enabled || key.isBlank()) modifier else modifier.alpha(0.6f),
            )
            GmcClaudeKeyDialogHost()
        }
    }
}

/** The same settings as touch rows, for the mobile settings page. */
@Composable
internal fun GmcClaudeMobileRows() {
    val context = LocalContext.current
    val enabled = remember(revision) { GmcClaudePrefs.isEnabled(context) }
    val key = remember(revision) { GmcClaudePrefs.apiKey(context) }
    MobileSettingsRow(
        title = TITLE_SWITCH,
        subtitle = DESC_SWITCH,
        value = if (enabled) "On" else "Off",
        toggleChecked = enabled,
        onClick = { onGmcClaudeRowClick(context, 160) },
    )
    MobileSettingsRow(
        icon = Icons.Default.VpnKey,
        title = TITLE_KEY,
        subtitle = DESC_KEY,
        value = maskKey(key),
        onClick = { onGmcClaudeRowClick(context, 161) },
    )
    MobileSettingsRow(
        icon = Icons.Default.QueryStats,
        title = TITLE_STATS,
        subtitle = DESC_STATS,
        value = statsSummary(remember(revision) { GmcSyncStats.snapshot(context) }),
        onClick = { onGmcClaudeRowClick(context, 162) },
    )
    val debugOn = remember(revision) { com.arflix.tv.ui.screens.player.subtitles.GmcSyncDebug.isOn(context) }
    MobileSettingsRow(
        title = TITLE_DEBUG,
        subtitle = DESC_DEBUG,
        value = if (debugOn) "On" else "Off",
        toggleChecked = debugOn,
        onClick = { onGmcClaudeRowClick(context, 169) },
    )
    GmcExtraMobileRows()
    GmcClaudeKeyDialogHost()
    GmcStatsDialogHost()
}

@Composable
private fun GmcClaudeKeyDialog(currentKey: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var value by remember(currentKey) { mutableStateOf(currentKey) }
    val inputFocus = remember { FocusRequester() }
    BackHandler { onDismiss() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(100)
        inputFocus.requestFocus()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(520.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(BackgroundElevated)
                .padding(24.dp)
        ) {
            Text(text = TITLE_KEY, style = ArflixTypography.sectionTitle, color = TextPrimary)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Από το console.anthropic.com → API keys. Άφησέ το κενό για διαγραφή.",
                style = ArflixTypography.caption,
                color = TextSecondary,
            )
            Spacer(modifier = Modifier.height(16.dp))
            androidx.compose.material3.OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                placeholder = { androidx.compose.material3.Text("sk-ant-...", color = TextSecondary.copy(alpha = 0.4f)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(inputFocus),
                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedBorderColor = Pink,
                    unfocusedBorderColor = TextSecondary.copy(alpha = 0.3f),
                ),
            )
            // Or paste it on the phone.
            Spacer(modifier = Modifier.height(12.dp))
            com.arflix.tv.ui.components.GmcPhoneQr(
                title = TITLE_KEY,
                fields = listOf(com.arflix.tv.server.GmcPhoneServer.Field("Anthropic API key (sk-ant-…)", secret = true)),
                onValues = { values -> values.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { value = it } },
                qrSize = 96.dp,
            )
            Spacer(modifier = Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GmcDialogButton("Άκυρο", TextSecondary, Modifier.weight(1f), onDismiss)
                GmcDialogButton("Αποθήκευση", Pink, Modifier.weight(1f)) { onSave(value) }
            }
        }
    }
}

@Composable
internal fun GmcDialogButton(label: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        colors = ClickableSurfaceDefaults.colors(
            containerColor = color.copy(alpha = 0.12f),
            focusedContainerColor = color.copy(alpha = 0.3f),
        ),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(vertical = 12.dp).fillMaxWidth(),
            textAlign = TextAlign.Center,
            color = color,
        )
    }
}

/** "AI 4 → 6 / 20" : original rules → GMC rules, out of the scans where AI could run. */
private fun statsSummary(s: GmcSyncStats.Snapshot): String =
    if (s.scansAiPossible == 0) "Καμία αναζήτηση ακόμα" else "AI ${s.originalAi} → ${s.gmcAi} / ${s.scansAiPossible}"

private fun percent(part: Int, whole: Int): String = if (whole == 0) "0%" else "${part * 100 / whole}%"

private fun statsText(s: GmcSyncStats.Snapshot): String = buildString {
    appendLine("Αναζητήσεις όπου μπορούσε να μπει AI: ${s.scansAiPossible}")
    appendLine("• Αρχικό ARVIO, μετάφραση AI: ${s.originalAi} (${percent(s.originalAi, s.scansAiPossible)})")
    appendLine("• GMC, μετάφραση AI: ${s.gmcAi} (${percent(s.gmcAi, s.scansAiPossible)})")
    appendLine("• Επιπλέον επεισόδια με AI λόγω GMC: ${s.gmcKeptAi}")
    appendLine()
    appendLine("Φινίρισμα χρονισμού: ${s.fineTuned} φορές, μέση διόρθωση ${s.averageFineTuneMs} ms")
    appendLine("Δεν μετρήθηκαν (λίγοι υπότιτλοι αναφοράς): ${s.unmeasured}")
    append("Αναζητήσεις χωρίς δυνατότητα AI: ${s.scansNoAi}")
}

@Composable
private fun GmcStatsDialogHost() {
    if (!showStatsDialog) return
    val context = LocalContext.current
    val snapshot = remember(revision) { GmcSyncStats.snapshot(context) }
    BackHandler { showStatsDialog = false }
    androidx.compose.ui.window.Dialog(onDismissRequest = { showStatsDialog = false }) {
        Column(
            modifier = Modifier
                .width(560.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(BackgroundElevated)
                .padding(24.dp)
        ) {
            Text(text = TITLE_STATS, style = ArflixTypography.sectionTitle, color = TextPrimary)
            Spacer(modifier = Modifier.height(12.dp))
            Text(text = statsText(snapshot), style = ArflixTypography.caption, color = TextPrimary)
            Spacer(modifier = Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GmcDialogButton("Μηδενισμός", TextSecondary, Modifier.weight(1f)) {
                    GmcSyncStats.reset(context)
                    revision++
                    gmcToast(context, "Τα στατιστικά μηδενίστηκαν")
                }
                GmcDialogButton("Κλείσιμο", Pink, Modifier.weight(1f)) { showStatsDialog = false }
            }
        }
    }
}

private tailrec fun Context.findGmcActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findGmcActivity()
    else -> null
}
