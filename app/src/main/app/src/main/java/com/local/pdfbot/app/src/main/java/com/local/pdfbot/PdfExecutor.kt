package com.local.pdfbot

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.io.ByteArrayOutputStream
import java.io.File

object PdfExecutor {
    fun runPipeline(
        context: Context,
        inputUris: List<Uri>,
        commands: List<PdfCommand>,
        outputUri: Uri
    ): String {
        val workDir = File(context.cacheDir, "pdf_work").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            var current = File(workDir, "step_0.pdf")
            if (inputUris.size > 1) {
                val merger = PDFMergerUtility()
                merger.destinationFileName = current.absolutePath
                val sources = inputUris.mapIndexed { idx, uri ->
                    File(workDir, "merge_$idx.pdf").also { target ->
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            target.outputStream().use { output -> input.copyTo(output) }
                        } ?: error("Could not read PDF #${idx + 1}")
                        merger.addSource(target)
                    }
                }
                merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())
                sources.forEach { it.delete() }
            } else {
                context.contentResolver.openInputStream(inputUris.first())?.use { input ->
                    current.outputStream().use { output -> input.copyTo(output) }
                } ?: error("Could not open selected PDF")
            }

            commands.forEachIndexed { index, cmd ->
                val next = File(workDir, "step_${index + 1}.pdf")
                applyCommand(current, next, cmd)
                current.delete()
                current = next
            }

            context.contentResolver.openOutputStream(outputUri)?.use { output ->
                current.inputStream().use { input -> input.copyTo(output) }
            } ?: error("Could not write output PDF")

            return "Done (${current.length() / 1024} KB)"
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun applyCommand(input: File, output: File, cmd: PdfCommand) {
        PDDocument.load(input, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            when (cmd) {
                is PdfCommand.Split -> PDDocument().use { out ->
                    cmd.pages.filter { it in 1..doc.numberOfPages }
                        .forEach { out.importPage(doc.getPage(it - 1)) }
                    require(out.numberOfPages > 0) { "No valid pages matched split range" }
                    out.save(output)
                }
                is PdfCommand.Remove -> {
                    val drop = cmd.pages.toSet()
                    PDDocument().use { out ->
                        for (i in 1..doc.numberOfPages) {
                            if (i !in drop) out.importPage(doc.getPage(i - 1))
                        }
                        require(out.numberOfPages > 0) { "Cannot remove every page" }
                        out.save(output)
                    }
                }
                is PdfCommand.Rotate -> {
                    val targets = cmd.pages?.toSet()
                    for (i in 1..doc.numberOfPages) {
                        if (targets == null || i in targets) {
                            val page = doc.getPage(i - 1)
                            page.rotation = (page.rotation + cmd.degrees) % 360
                        }
                    }
                    doc.save(output)
                }
                is PdfCommand.Reverse -> PDDocument().use { out ->
                    for (i in doc.numberOfPages downTo 1) {
                        out.importPage(doc.getPage(i - 1))
                    }
                    out.save(output)
                }
                is PdfCommand.StripMetadata -> {
                    doc.documentInformation = PDDocumentInformation()
                    doc.save(output)
                }
                is PdfCommand.Compress -> {
                    doc.pages.forEach { page ->
                        val res = page.resources ?: return@forEach
                        res.xObjectNames.toList().forEach { name ->
                            val xObj = res.getXObject(name)
                            if (xObj is PDImageXObject) {
                                val bmp = xObj.image ?: return@forEach
                                val jpgBytes = ByteArrayOutputStream().use { baos ->
                                    bmp.compress(
                                        Bitmap.CompressFormat.JPEG,
                                        (cmd.quality * 100).toInt().coerceIn(15, 95),
                                        baos
                                    )
                                    baos.toByteArray()
                                }
                                bmp.recycle()
                                BitmapFactory.decodeByteArray(jpgBytes, 0, jpgBytes.size)?.let { reBmp ->
                                    res.put(name, JPEGFactory.createFromImage(doc, reBmp, cmd.quality))
                                    reBmp.recycle()
                                }
                            }
                        }
                    }
                    doc.save(output)
                }
            }
        }
    }
}
