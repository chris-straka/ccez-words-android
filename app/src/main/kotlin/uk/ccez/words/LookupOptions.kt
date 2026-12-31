package uk.ccez.words

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp

@Composable internal fun LookupOptions(model: Study) {
    val lookup = model.store.lookups
    val server by lookup.server.collectAsState()
    val online by lookup.online.collectAsState()
    var address by rememberSaveable { mutableStateOf(lookup.manual) }
    val valid = address.isBlank() || wordsOrigin(address) != null
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("AI on word taps", Modifier.weight(1f), color = Ink, fontSize = 16.sp)
        Switch(online, { lookup.configure(lookup.manual, it) }, enabled = server != null)
    }
    OutlinedTextField(address, { address = it.trim() }, Modifier.fillMaxWidth(),
        label = { Text("Words server") }, placeholder = { Text(server ?: "https://") },
        isError = !valid, singleLine = true)
    if (address != lookup.manual) TextButton(enabled = valid, onClick = { lookup.configure(address, online); model.refresh() }) {
        Text(if (address.isBlank()) "Use linked server" else "Save server")
    }

    val lang = languageCode(model.lang) ?: return
    val packs = lookup.packs
    val states by packs.states.collectAsState()
    val status = states[lang] ?: packs.status(lang)
    val ready = status == PackStatus.READY || status == PackStatus.UPDATE_FAILED
    val busy = status == PackStatus.FETCHING
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) packs.importPack(lang, uri)
    }
    Text("Offline " + language(lang), color = Ink, fontWeight = Heavy)
    val label = when (status) {
        PackStatus.FETCHING -> "Preparing…"
        PackStatus.READY -> "Installed"
        PackStatus.ABSENT -> dictionaryFile(lang)
        PackStatus.FAILED -> "Unavailable · " + dictionaryFile(lang)
        PackStatus.UPDATE_FAILED -> "Update failed · previous copy kept"
    }
    Text(label, color = Muted, fontSize = 14.sp)
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    else Row {
        if (server != null) TextButton(onClick = { packs.prepare(lang, server, force = true) }) {
            Text(if (ready) "Update" else "Download")
        }
        TextButton(onClick = { pick.launch(arrayOf("*/*")) }) { Text("Import") }
        if (ready) TextButton(onClick = { packs.remove(lang) }) { Text("Remove") }
    }
    if (ready) Text(when (lang) {
        "zh" -> "CC-CEDICT · CC BY-SA 4.0"
        "ja" -> "JMdict (EDRDG) · CC BY-SA 4.0"
        else -> "Wiktionary via kaikki.org · CC BY-SA 4.0"
    }, color = Muted, fontSize = 12.sp)
}
