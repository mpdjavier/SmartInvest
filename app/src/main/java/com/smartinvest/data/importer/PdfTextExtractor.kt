package com.smartinvest.data.importer

import android.content.Context
import com.smartinvest.di.IoDispatcher
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PdfTextExtractor @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    private val initialized = AtomicBoolean(false)

    suspend fun extractText(bytes: ByteArray): Result<String> = withContext(io) {
        runCatching {
            if (initialized.compareAndSet(false, true)) {
                PDFBoxResourceLoader.init(context.applicationContext)
            }
            val tempFile = File.createTempFile("broker_stmt_", ".pdf", context.cacheDir)
            try {
                tempFile.writeBytes(bytes)
                PDDocument.load(tempFile).use { document ->
                    val stripper = PDFTextStripper().apply {
                        sortByPosition = true
                    }
                    stripper.getText(document)
                }
            } finally {
                runCatching { tempFile.delete() }
            }
        }
    }
}
