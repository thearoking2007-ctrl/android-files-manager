package com.clean.files.ui.viewers

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.clean.files.R
import com.clean.files.databinding.ActivityTextEditorBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter

/**
 * Universal Zero-Dependency Text & Code Editor.
 * Supports viewing, editing, saving, sharing, and external opening for all code and document formats.
 */
class TextEditorActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTextEditorBinding

    private var filePath: String = ""
    private var fileUriStr: String? = null
    private var fileName: String = "Untitled"
    private var originalContent: String = ""
    private var isModified: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTextEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)

        fileUriStr = intent.getStringExtra("EXTRA_FILE_URI")
        filePath = intent.getStringExtra("EXTRA_FILE_PATH") ?: ""
        fileName = intent.getStringExtra("EXTRA_FILE_NAME") ?: run {
            if (filePath.isNotEmpty()) File(filePath).name else "Untitled"
        }

        updateTitle()
        val ext = fileName.substringAfterLast('.', "").uppercase()
        binding.toolbarEditor.subtitle = if (ext.isNotEmpty()) "$ext Document" else "Plain Text"

        binding.toolbarEditor.setNavigationOnClickListener { handleBackPress() }

        binding.btnEditorSave.setOnClickListener { saveFile() }
        binding.btnEditorShare.setOnClickListener { shareFile() }
        binding.btnEditorExternal.setOnClickListener { openExternal() }

        setupTextWatcher()
        setupBackDispatcher()
        loadFileContent()
    }

    private fun updateTitle() {
        binding.toolbarEditor.title = if (isModified) "$fileName *" else fileName
    }

    private fun setupTextWatcher() {
        binding.etEditorContent.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val currentText = s?.toString() ?: ""
                val modified = currentText != originalContent
                if (modified != isModified) {
                    isModified = modified
                    updateTitle()
                }
                updateStats(currentText)
            }
        })
    }

    private fun updateStats(text: String) {
        val lines = if (text.isEmpty()) 0 else text.count { it == '\n' } + 1
        val chars = text.length
        binding.tvEditorStats.text = "Lines: $lines | Chars: $chars"
    }

    private fun setupBackDispatcher() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleBackPress()
            }
        })
    }

    private fun handleBackPress() {
        if (isModified) {
            AlertDialog.Builder(this)
                .setTitle("Unsaved Changes")
                .setMessage("Do you want to save changes to $fileName before leaving?")
                .setPositiveButton("Save") { _, _ ->
                    saveFile { finish() }
                }
                .setNegativeButton("Discard") { _, _ ->
                    finish()
                }
                .setNeutralButton("Cancel", null)
                .show()
        } else {
            finish()
        }
    }

    private fun loadFileContent() {
        lifecycleScope.launch {
            val content = withContext(Dispatchers.IO) {
                readContent()
            }
            originalContent = content
            binding.etEditorContent.setText(content)
            isModified = false
            updateTitle()
            updateStats(content)
        }
    }

    private fun readContent(): String {
        try {
            // 1. Direct file path if available
            if (filePath.isNotEmpty()) {
                val file = File(filePath)
                if (file.exists() && file.canRead()) {
                    return file.readText(Charsets.UTF_8)
                }
            }

            // 2. URI streaming
            val uriStr = fileUriStr ?: intent.dataString
            if (uriStr != null) {
                val uri = Uri.parse(uriStr)
                if (uri.scheme == "file") {
                    val path = uri.path
                    if (path != null) {
                        val file = File(path)
                        if (file.exists() && file.canRead()) {
                            filePath = file.absolutePath
                            return file.readText(Charsets.UTF_8)
                        }
                    }
                }

                contentResolver.openInputStream(uri)?.use { stream ->
                    BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                        return reader.readText()
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return ""
    }

    private fun saveFile(onSuccess: (() -> Unit)? = null) {
        val newContent = binding.etEditorContent.text.toString()

        lifecycleScope.launch {
            val success = withContext(Dispatchers.IO) {
                writeContent(newContent)
            }

            if (success) {
                originalContent = newContent
                isModified = false
                updateTitle()
                Toast.makeText(this@TextEditorActivity, "Saved $fileName", Toast.LENGTH_SHORT).show()
                onSuccess?.invoke()
            } else {
                Toast.makeText(this@TextEditorActivity, "Failed to save file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun writeContent(content: String): Boolean {
        try {
            // 1. Direct file path
            if (filePath.isNotEmpty()) {
                val file = File(filePath)
                file.writeText(content, Charsets.UTF_8)
                return true
            }

            // 2. URI output stream
            val uriStr = fileUriStr ?: intent.dataString
            if (uriStr != null) {
                val uri = Uri.parse(uriStr)
                if (uri.scheme == "file") {
                    val path = uri.path
                    if (path != null) {
                        File(path).writeText(content, Charsets.UTF_8)
                        return true
                    }
                }

                contentResolver.openOutputStream(uri, "wt")?.use { stream ->
                    OutputStreamWriter(stream, Charsets.UTF_8).use { writer ->
                        writer.write(content)
                        writer.flush()
                        return true
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return false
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

    private fun shareFile() {
        try {
            val uri = getShareableUri()
            val intent = Intent(Intent.ACTION_SEND).apply {
                if (uri != null) {
                    type = "text/*"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } else {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, binding.etEditorContent.text.toString())
                }
            }
            startActivity(Intent.createChooser(intent, "Share $fileName"))
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(this, "Failed to share file", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openExternal() {
        try {
            val uri = getShareableUri() ?: return
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "text/plain")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(Intent.createChooser(intent, "Open with"))
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(this, "No external app found", Toast.LENGTH_SHORT).show()
        }
    }
}
