package com.clean.files.ui.viewers

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.clean.files.databinding.ActivityPdfViewerBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Native Zero-Dependency PDF Viewer using Android's PdfRenderer.
 * Supports direct file descriptor streaming, Scoped Storage content streaming,
 * pinch-to-zoom, pan gestures, and external reader fallback.
 */
class PdfViewerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPdfViewerBinding
    private var fileDescriptor: ParcelFileDescriptor? = null
    private var pdfRenderer: PdfRenderer? = null
    private var currentPage: PdfRenderer.Page? = null
    private var currentPageIndex = 0

    private var filePath: String = ""
    private var fileUriStr: String? = null
    private var fileName: String = "PDF Document"

    private var zoomScale = 1.0f
    private var zoomTransX = 0f
    private var zoomTransY = 0f
    private lateinit var scaleDetector: ScaleGestureDetector
    private lateinit var gestureDetector: GestureDetector

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPdfViewerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        fileUriStr = intent.getStringExtra("EXTRA_FILE_URI")
        filePath = intent.getStringExtra("EXTRA_FILE_PATH") ?: ""
        fileName = intent.getStringExtra("EXTRA_FILE_NAME") ?: "PDF Document"

        binding.toolbarPdf.title = fileName
        binding.toolbarPdf.setNavigationOnClickListener { finish() }

        binding.btnPdfShare.setOnClickListener { sharePdf() }
        binding.btnPdfExternal.setOnClickListener { openInExternalApp() }
        binding.btnPdfErrorExternal.setOnClickListener { openInExternalApp() }

        binding.btnPdfPrev.setOnClickListener {
            if (currentPageIndex > 0) {
                renderPage(currentPageIndex - 1)
            }
        }

        binding.btnPdfNext.setOnClickListener {
            val pageCount = pdfRenderer?.pageCount ?: 0
            if (currentPageIndex < pageCount - 1) {
                renderPage(currentPageIndex + 1)
            }
        }

        setupZoomAndPanGestures()
        loadPdf()
    }

    private fun loadPdf() {
        binding.pbPdfLoading.visibility = View.VISIBLE
        binding.layoutPdfError.visibility = View.GONE

        lifecycleScope.launch {
            try {
                val fd = withContext(Dispatchers.IO) {
                    resolvePdfFileDescriptor()
                }

                if (fd != null) {
                    fileDescriptor = fd
                    pdfRenderer = PdfRenderer(fd)
                    binding.pbPdfLoading.visibility = View.GONE
                    val pageCount = pdfRenderer?.pageCount ?: 0
                    if (pageCount > 0) {
                        renderPage(0)
                    } else {
                        showError("PDF has no pages")
                    }
                } else {
                    showError("Could not read PDF file")
                }
            } catch (e: Exception) {
                e.printStackTrace()
                showError("Unable to open PDF: ${e.localizedMessage ?: "Unknown error"}")
            }
        }
    }

    private fun resolvePdfFileDescriptor(): ParcelFileDescriptor? {
        // 1. Try direct path first (fastest, zero disk copy)
        if (filePath.isNotEmpty()) {
            val file = File(filePath)
            if (file.exists() && file.canRead()) {
                return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            }
        }

        // 2. Try URI
        val uriStr = fileUriStr ?: intent.dataString
        if (uriStr != null) {
            val uri = Uri.parse(uriStr)

            // If file:// URI
            if (uri.scheme == "file") {
                val path = uri.path
                if (path != null) {
                    val file = File(path)
                    if (file.exists() && file.canRead()) {
                        filePath = file.absolutePath
                        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                    }
                }
            }

            // If content:// URI
            try {
                // Try openFileDescriptor directly from contentResolver
                val pfd = contentResolver.openFileDescriptor(uri, "r")
                if (pfd != null) return pfd
            } catch (e: Exception) {
                // Fall back to copying stream
            }

            // Copy to temp file in cache
            val tempFile = File(cacheDir, "pdf_preview_${System.currentTimeMillis()}.pdf")
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output)
                }
            }
            if (tempFile.exists() && tempFile.length() > 0) {
                filePath = tempFile.absolutePath
                return ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY)
            }
        }

        return null
    }

    private fun renderPage(pageIndex: Int) {
        val renderer = pdfRenderer ?: return
        currentPage?.close()

        currentPage = renderer.openPage(pageIndex)
        currentPageIndex = pageIndex

        // Reset zoom & pan when navigating pages
        resetZoom()

        val page = currentPage!!
        // Render in RGB_565 to preserve memory
        val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.RGB_565)
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

        binding.ivPdfPage.setImageBitmap(bitmap)
        binding.tvPdfPageInfo.text = "Page ${pageIndex + 1} / ${renderer.pageCount}"

        binding.btnPdfPrev.isEnabled = pageIndex > 0
        binding.btnPdfNext.isEnabled = pageIndex < renderer.pageCount - 1
    }

    private fun resetZoom() {
        zoomScale = 1.0f
        zoomTransX = 0f
        zoomTransY = 0f
        binding.ivPdfPage.scaleX = 1.0f
        binding.ivPdfPage.scaleY = 1.0f
        binding.ivPdfPage.translationX = 0f
        binding.ivPdfPage.translationY = 0f
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupZoomAndPanGestures() {
        scaleDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoomScale *= detector.scaleFactor
                zoomScale = zoomScale.coerceIn(1.0f, 4.0f)
                binding.ivPdfPage.scaleX = zoomScale
                binding.ivPdfPage.scaleY = zoomScale
                return true
            }
        })

        gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (zoomScale > 1.05f) {
                    resetZoom()
                } else {
                    zoomScale = 2.0f
                    binding.ivPdfPage.animate().scaleX(2.0f).scaleY(2.0f).setDuration(200).start()
                }
                return true
            }
        })

        var startX = 0f
        var startY = 0f

        binding.ivPdfPage.setOnTouchListener { _, event ->
            scaleDetector.onTouchEvent(event)
            gestureDetector.onTouchEvent(event)

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.x
                    startY = event.y
                }
                MotionEvent.ACTION_MOVE -> {
                    if (zoomScale > 1.05f) {
                        val dx = event.x - startX
                        val dy = event.y - startY
                        zoomTransX += dx
                        zoomTransY += dy
                        binding.ivPdfPage.translationX = zoomTransX
                        binding.ivPdfPage.translationY = zoomTransY
                        startX = event.x
                        startY = event.y
                    }
                }
            }
            true
        }
    }

    private fun showError(message: String) {
        binding.pbPdfLoading.visibility = View.GONE
        binding.layoutPdfError.visibility = View.VISIBLE
        binding.tvPdfErrorMsg.text = message
    }

    private fun getShareableUri(): Uri? {
        if (filePath.isNotEmpty()) {
            val file = File(filePath)
            if (file.exists()) {
                return FileProvider.getUriForFile(this, "com.clean.files.fileprovider", file)
            }
        }
        val uriStr = fileUriStr ?: intent.dataString
        return if (uriStr != null) Uri.parse(uriStr) else null
    }

    private fun openInExternalApp() {
        try {
            val uri = getShareableUri() ?: return
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(Intent.createChooser(intent, "Open PDF with"))
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(this, "No external PDF viewer installed", Toast.LENGTH_SHORT).show()
        }
    }

    private fun sharePdf() {
        try {
            val uri = getShareableUri() ?: return
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Share $fileName"))
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(this, "Failed to share PDF", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        currentPage?.close()
        pdfRenderer?.close()
        fileDescriptor?.close()
        super.onDestroy()
    }
}
