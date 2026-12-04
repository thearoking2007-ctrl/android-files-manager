package com.clean.files.ui.viewers

import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.clean.files.databinding.ActivityTextViewerBinding
import java.io.BufferedReader
import java.io.InputStreamReader

class TextViewerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTextViewerBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTextViewerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val uriStr = intent.getStringExtra("EXTRA_FILE_URI")
        val fileName = intent.getStringExtra("EXTRA_FILE_NAME") ?: "Text File"

        binding.toolbarText.title = fileName
        binding.toolbarText.setNavigationOnClickListener { finish() }

        if (uriStr != null) {
            loadTextContent(Uri.parse(uriStr))
        }
    }

    private fun loadTextContent(uri: Uri) {
        try {
            contentResolver.openInputStream(uri)?.use { inputStream ->
                val reader = BufferedReader(InputStreamReader(inputStream))
                val sb = StringBuilder()
                var line: String?
                var lineCount = 0
                // Read up to 2000 lines max for fast UI responsiveness on low RAM phones
                while (reader.readLine().also { line = it } != null && lineCount < 2000) {
                    sb.append(line).append("\n")
                    lineCount++
                }
                binding.tvFileContent.text = sb.toString()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(this, "Error reading file", Toast.LENGTH_SHORT).show()
        }
    }
}
