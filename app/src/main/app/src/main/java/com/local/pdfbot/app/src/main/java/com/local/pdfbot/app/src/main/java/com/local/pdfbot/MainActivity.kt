package com.local.pdfbot

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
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
        setContent {
            MaterialTheme {
                PdfBotScreen()
            }
        }
    }
}

private fun formatCommand(cmd: PdfCommand): String = when (cmd) {
    is PdfCommand.Split -> "Keep pages: ${cmd.pages.joinToString(", ")}"
    is PdfCommand.Remove -> "Remove pages: ${cmd.pages.joinToString(", ")}"
    is PdfCommand.Rotate -> {
        val target = cmd.pages?.let { "pages ${it.joinToString(", ")}" } ?: "all pages"
        "Rotate $target by ${cmd.degrees}°"
    }
    is PdfCommand.Compress -> "Compress images to ${(cmd.quality * 100).toInt()}% JPEG quality"
    is PdfCommand.Reverse -> "Reverse page order"
    is PdfCommand.StripMetadata -> "Strip document metadata"
}

@Composable
private fun PdfBotScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var prompt by remember { mutableStateOf("split 1-3 then rotate 90 then compress low") }
    var status by remember { mutableStateOf("Initializing PDF engine...") }
    var busy by remember { mutableStateOf(false) }

    val parsedCommands by remember(prompt) {
        derivedStateOf { CommandParser.parse(prompt) }
    }

    LaunchedEffect(Unit) {
        val initResult = runCatching {
            withContext(Dispatchers.IO) {
                PDFBoxResourceLoader.init(context.applicationContext)
            }
        }
        status = if (initResult.isFailure) {
            "Init error:\n${initResult.exceptionOrNull()?.message}"
        } else {
            "Pick 1 or more PDFs (multiple PDFs merge automatically)."
        }
    }

    val pickPdfs = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            selectedUris = uris
            status = "Selected ${uris.size} PDF(s). Check preview below and tap Run & Save PDF."
        }
    }

    val savePdf = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { outUri ->
        if (outUri == null || selectedUris.isEmpty()) return@rememberLauncherForActivityResult
        if (parsedCommands.isEmpty() && selectedUris.size == 1) {
            status = "No valid command matched yet."
            return@rememberLauncherForActivityResult
        }
        busy = true
        status = "Running ${parsedCommands.size} step(s)..."
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    PdfExecutor.runPipeline(context, selectedUris, parsedCommands, outUri)
                }
            }
            busy = false
            status = result.fold(
                onSuccess = { it },
                onFailure = { "Error:\n${it.stackTraceToString()}" }
            )
        }
    }

    val canRun = selectedUris.isNotEmpty() && !busy && (parsedCommands.isNotEmpty() || selectedUris.size > 1)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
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
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text("Planned steps", style = MaterialTheme.typography.titleSmall)
                if (selectedUris.size > 1) {
                    Text("• Merge ${selectedUris.size} selected PDFs first", style = MaterialTheme.typography.bodySmall)
                }
                if (parsedCommands.isEmpty()) {
                    Text(
                        if (selectedUris.size > 1) {
                            "No extra edits — will save merged PDF as-is."
                        } else {
                            "No command matched. Try: split 1-3, remove 2, rotate 90, reverse, strip metadata, compress low"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    parsedCommands.forEachIndexed { idx, cmd ->
                        Text(
                            "${idx + 1}. ${formatCommand(cmd)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
        Button(
            onClick = { savePdf.launch("edited.pdf") },
            enabled = canRun
        ) {
            Text("Run & Save PDF")
        }
        if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        SelectionContainer {
            Text(status, style = MaterialTheme.typography.bodySmall)
        }
    }
}
