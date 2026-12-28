package com.almizan.accounting.util

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.math.roundToInt

/**
 * Direct Android System PrintManager integration allowing zero-loss Vector PDF printing
 * for both custom-millimeter Thermal Barcode Labels and ISO A4 Invoices/Reports to any
 * Wi-Fi / USB-OTG / Bluetooth / Mopria Android Print Service printer.
 */
object AndroidSystemPrintHelper {

    fun printVectorLabelPdf(
        context: Context,
        pdfFile: File,
        jobTitle: String,
        widthMm: Int,
        heightMm: Int
    ): Result<Unit> = runCatching {
        require(pdfFile.exists() && pdfFile.length() > 0L) { "ملف الملصق المتجهي PDF غير جاهز" }
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
            ?: error("خدمة الطباعة في أندرويد غير متوفرة على هذا الجهاز")

        // PrintAttributes.MediaSize dimensions are in mils (1/1000th of an inch)
        val widthMils = ((widthMm.coerceIn(20, 110) / 25.4f) * 1000f).roundToInt().coerceAtLeast(750)
        val heightMils = ((heightMm.coerceIn(15, 100) / 25.4f) * 1000f).roundToInt().coerceAtLeast(550)
        val customMedia = PrintAttributes.MediaSize(
            "ALMIZAN_LABEL_${widthMm}X${heightMm}MM",
            "ملصق باركود ${widthMm}×${heightMm} مم",
            widthMils,
            heightMils
        )
        val attrs = PrintAttributes.Builder()
            .setMediaSize(customMedia)
            .setColorMode(PrintAttributes.COLOR_MODE_MONOCHROME)
            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            .build()

        printManager.print(jobTitle, PdfFilePrintAdapter(pdfFile, jobTitle), attrs)
    }

    fun printA4DocumentPdf(
        context: Context,
        pdfFile: File,
        jobTitle: String,
        monochrome: Boolean = false
    ): Result<Unit> = runCatching {
        require(pdfFile.exists() && pdfFile.length() > 0L) { "ملف المستند PDF غير جاهز" }
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
            ?: error("خدمة الطباعة في أندرويد غير متوفرة على هذا الجهاز")

        val attrs = PrintAttributes.Builder()
            .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
            .setColorMode(
                if (monochrome) PrintAttributes.COLOR_MODE_MONOCHROME
                else PrintAttributes.COLOR_MODE_COLOR
            )
            .build()

        printManager.print(jobTitle, PdfFilePrintAdapter(pdfFile, jobTitle), attrs)
    }

    private class PdfFilePrintAdapter(
        private val file: File,
        private val docName: String
    ) : PrintDocumentAdapter() {

        override fun onLayout(
            oldAttributes: PrintAttributes?,
            newAttributes: PrintAttributes,
            cancellationSignal: CancellationSignal?,
            callback: LayoutResultCallback,
            extras: Bundle?
        ) {
            if (cancellationSignal?.isCanceled == true) {
                callback.onLayoutCancelled()
                return
            }
            val info = PrintDocumentInfo.Builder("$docName.pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
                .build()
            callback.onLayoutFinished(info, true)
        }

        override fun onWrite(
            pages: Array<out PageRange>?,
            destination: ParcelFileDescriptor,
            cancellationSignal: CancellationSignal?,
            callback: WriteResultCallback
        ) {
            try {
                FileInputStream(file).use { input ->
                    FileOutputStream(destination.fileDescriptor).use { output ->
                        val buffer = ByteArray(16384)
                        var read: Int
                        while (input.read(buffer).also { read = it } >= 0) {
                            if (cancellationSignal?.isCanceled == true) {
                                callback.onWriteCancelled()
                                return
                            }
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                    }
                }
                callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) {
                callback.onWriteFailed(e.message)
            }
        }
    }
}
