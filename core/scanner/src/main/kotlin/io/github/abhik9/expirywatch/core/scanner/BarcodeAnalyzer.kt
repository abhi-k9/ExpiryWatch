package io.github.abhik9.expirywatch.core.scanner

import androidx.camera.core.ImageAnalysis

/**
 * Owns every CameraX frame passed to `analyze`. Close the frame exactly once after decoding
 * finishes, including on failures, so CameraX can deliver the next frame. For asynchronous
 * engines the completion callback owns that close. The scanner closes the analyzer on teardown.
 */
interface BarcodeAnalyzer :
    ImageAnalysis.Analyzer,
    AutoCloseable

/**
 * Creates the analyzer for the scanner screen. Each distribution flavor binds its own: Google ML
 * Kit for the Play Store build, ZXing for the fully open-source build.
 */
fun interface BarcodeAnalyzerFactory {
    /** @param onBarcodeDetected called with the raw value of each barcode found, on any thread. */
    fun create(onBarcodeDetected: (String) -> Unit): BarcodeAnalyzer
}
