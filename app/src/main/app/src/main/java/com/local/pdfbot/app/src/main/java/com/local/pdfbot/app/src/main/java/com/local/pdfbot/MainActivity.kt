package com.local.pdfbot

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
        setContent {
            MaterialTheme {
                PdfBotScreen()
            }
        }
    }
}

@Composable
private fun PdfBotScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var prompt by remember { mutableStateOf("split 1-3 then rotate 90 then compress low") }
    var status by remember { mutableStateOf("Pick 1 or more PDFs (multiple PDFs merge automatically).") }
    var busy by remember { mutableStateOf(false) }

    val pickPdfs = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            selectedUris = uris
            status = "Selected ${uris.size} PDF(s). Enter command and tap Run."
        }
    }

    val savePdf = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { outUri ->
        if (outUri == null || selectedUris.isEmpty()) return@rememberLauncherForActivityResult
        val commands = CommandParser.parse(prompt)
        if (commands.isEmpty() && selectedUris.size == 1) {
            status = "No command matched. Try: split 1-3, remove 2, rotate 90, reverse, strip metadata, compress low"
            return@rememberLauncherForActivityResult
        }
        busy = true
        status = "Running ${commands.size} step(s)..."
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    PdfExecutor.runPipeline(context, selectedUris, commands, outUri)
                }
            }
            busy = false
            status = result.fold(
                onSuccess = { it },
                onFailure = { "Error: ${it.message ?: "Failed"}" }
            )
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("PDF Command Bot", style = MaterialTheme.typography.headlineSmall)
        Button(onClick = { pickPdfs.launch(arrayOf("application/pdf")) }, enabled = !busy) {
            Text(if (selectedUris.isEmpty()) "Select PDF(s)" else "Selected: ${selectedUris.size} PDF(s)")
        }
        OutlinedTextField(
            value = prompt,
            onValueChange = { prompt = it },
            label = { Text("Command (separate steps with 'then' or ';')") },
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            onClick = { savePdf.launch("edited.pdf") },
            enabled = selectedUris.isNotEmpty() && !busy
        ) {
            Text("Run & Save PDF")
        }
        if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        Text(status, style = MaterialTheme.typography.bodyMedium)
    }
}
