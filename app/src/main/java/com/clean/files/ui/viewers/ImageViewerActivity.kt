package com.clean.files.ui.viewers

import android.app.AlertDialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import coil.load
import com.clean.files.R
import com.clean.files.core.utils.FileUtils
import com.clean.files.core.utils.MediaViewerManager
import com.clean.files.data.model.FileCategory
import com.clean.files.data.model.FileItem
import com.clean.files.data.repository.FileRepository
import com.clean.files.databinding.ActivityImageViewerBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ImageViewerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityImageViewerBinding
    private lateinit var repository: FileRepository

    private val photos = mutableListOf<FileItem>()
    private var currentPhotoIndex = 0
    private var dimensions: String = "N/A"
    private var areBarsVisible = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityImageViewerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = FileRepository(this)

        val uriStr = intent.getStringExtra("EXTRA_IMAGE_URI")
        val name = intent.getStringExtra("EXTRA_IMAGE_NAME") ?: "Image"
        val path = intent.getStringExtra("EXTRA_IMAGE_PATH") ?: ""
        val size = intent.getLongExtra("EXTRA_IMAGE_SIZE", 0L)
        val date = intent.getLongExtra("EXTRA_IMAGE_DATE", 0L)
        val mime = intent.getStringExtra("EXTRA_IMAGE_MIME") ?: "image/jpeg"

        // Use MediaViewerManager.photoList if available, otherwise single fallback
        if (MediaViewerManager.photoList.isNotEmpty()) {
            photos.addAll(MediaViewerManager.photoList)
            currentPhotoIndex = if (uriStr != null) {
                photos.indexOfFirst { it.uri.toString() == uriStr }.coerceAtLeast(0)
            } else {
                MediaViewerManager.currentPhotoIndex.coerceIn(0, photos.size - 1)
            }
        } else if (uriStr != null) {
            photos.add(
                FileItem(
                    id = uriStr.hashCode().toLong(),
                    name = name,
                    path = path,
                    uri = Uri.parse(uriStr),
                    size = size,
                    dateModified = date,
                    mimeType = mime,
                    category = FileCategory.IMAGE
                )
            )
            currentPhotoIndex = 0
        }

        setupViewPager()
        setupListeners()
        updateCurrentPhoto(currentPhotoIndex)
    }

    private fun setupViewPager() {
        val adapter = PhotoPagerAdapter(photos) {
            // Tap photo to toggle top and bottom bars for full immersion
            areBarsVisible = !areBarsVisible
            val visibility = if (areBarsVisible) View.VISIBLE else View.GONE
            binding.photoTopBar.visibility = visibility
            binding.photoBottomScroll.visibility = visibility
        }

        binding.viewPagerPhotos.adapter = adapter
        binding.viewPagerPhotos.setCurrentItem(currentPhotoIndex, false)

        binding.viewPagerPhotos.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                currentPhotoIndex = position
                MediaViewerManager.currentPhotoIndex = position
                updateCurrentPhoto(position)
            }
        })
    }

    private fun updateCurrentPhoto(position: Int) {
        if (position !in photos.indices) return
        val currentPhoto = photos[position]
        binding.tvPhotoName.text = currentPhoto.name
        calculateDimensions(currentPhoto.uri)
    }

    private fun getCurrentPhoto(): FileItem? {
        return photos.getOrNull(currentPhotoIndex)
    }

    private fun setupListeners() {
        binding.btnPhotoBack.setOnClickListener {
            finish()
        }

        // 1. Share Photo
        binding.btnActionShare.setOnClickListener {
            val photo = getCurrentPhoto() ?: return@setOnClickListener
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = photo.mimeType
                putExtra(Intent.EXTRA_STREAM, photo.uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Share ${photo.name}"))
        }

        // 2. Set as Wallpaper
        binding.btnActionWallpaper.setOnClickListener {
            val photo = getCurrentPhoto() ?: return@setOnClickListener
            try {
                val intent = Intent(Intent.ACTION_ATTACH_DATA).apply {
                    setDataAndType(photo.uri, photo.mimeType)
                    putExtra("mimeType", photo.mimeType)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(intent, "Set as Wallpaper"))
            } catch (e: Exception) {
                e.printStackTrace()
                Toast.makeText(this, "Could not open wallpaper chooser", Toast.LENGTH_SHORT).show()
            }
        }

        // 3. Rename Photo
        binding.btnActionRename.setOnClickListener {
            showRenameDialog()
        }

        // 4. Move to Folder
        binding.btnActionMove.setOnClickListener {
            showMoveDialog()
        }

        // 5. File Details / Location
        binding.btnActionDetails.setOnClickListener {
            val photo = getCurrentPhoto() ?: return@setOnClickListener
            val sheet = FileDetailsBottomSheet.newInstance(
                name = photo.name,
                path = photo.path,
                size = photo.size,
                date = photo.dateModified,
                format = photo.mimeType,
                dimensions = dimensions
            )
            sheet.show(supportFragmentManager, "FileDetailsBottomSheet")
        }

        // 6. Delete Photo
        binding.btnActionDelete.setOnClickListener {
            showDeleteDialog()
        }
    }

    private fun calculateDimensions(uri: Uri) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                contentResolver.openInputStream(uri)?.use { stream ->
                    val options = BitmapFactory.Options().apply {
                        inJustDecodeBounds = true
                    }
                    BitmapFactory.decodeStream(stream, null, options)
                    if (options.outWidth > 0 && options.outHeight > 0) {
                        dimensions = "${options.outWidth} x ${options.outHeight}"
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private fun showRenameDialog() {
        val photo = getCurrentPhoto() ?: return
        val input = EditText(this).apply {
            setText(photo.name)
            val dot = photo.name.lastIndexOf('.')
            setSelection(if (dot > 0) dot else photo.name.length)
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.action_rename)
            .setView(input)
            .setPositiveButton(R.string.save) { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotEmpty() && newName != photo.name) {
                    lifecycleScope.launch {
                        val success = repository.renameFile(photo, newName)
                        if (success) {
                            val updated = photo.copy(name = newName)
                            photos[currentPhotoIndex] = updated
                            binding.tvPhotoName.text = newName
                            Toast.makeText(this@ImageViewerActivity, "Renamed successfully", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(this@ImageViewerActivity, "Rename failed", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showMoveDialog() {
        val photo = getCurrentPhoto() ?: return
        if (photo.path.isEmpty()) {
            Toast.makeText(this, "Cannot locate file path for moving", Toast.LENGTH_SHORT).show()
            return
        }

        val destinations = arrayOf("Pictures", "DCIM", "Download", "Documents")
        AlertDialog.Builder(this)
            .setTitle("Move photo to:")
            .setItems(destinations) { _, which ->
                val destDirName = destinations[which]
                val destDir = File(Environment.getExternalStorageDirectory(), destDirName)
                if (!destDir.exists()) destDir.mkdirs()

                lifecycleScope.launch {
                    val source = File(photo.path)
                    val target = File(destDir, source.name)
                    val success = withContext(Dispatchers.IO) {
                        source.renameTo(target)
                    }
                    if (success) {
                        photos[currentPhotoIndex] = photo.copy(path = target.absolutePath)
                        Toast.makeText(this@ImageViewerActivity, "Moved to $destDirName", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this@ImageViewerActivity, "Move failed", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showDeleteDialog() {
        val photo = getCurrentPhoto() ?: return
        AlertDialog.Builder(this)
            .setTitle("Delete Photo?")
            .setMessage("Are you sure you want to permanently delete ${photo.name}?")
            .setPositiveButton(R.string.action_delete) { _, _ ->
                lifecycleScope.launch {
                    val deleted = repository.deleteFile(photo)
                    if (deleted) {
                        Toast.makeText(this@ImageViewerActivity, "Deleted", Toast.LENGTH_SHORT).show()
                        photos.removeAt(currentPhotoIndex)
                        if (photos.isEmpty()) {
                            finish()
                        } else {
                            currentPhotoIndex = currentPhotoIndex.coerceAtMost(photos.size - 1)
                            binding.viewPagerPhotos.adapter?.notifyDataSetChanged()
                            binding.viewPagerPhotos.setCurrentItem(currentPhotoIndex, false)
                            updateCurrentPhoto(currentPhotoIndex)
                        }
                    } else {
                        Toast.makeText(this@ImageViewerActivity, "Failed to delete", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private class PhotoPagerAdapter(
        private val items: List<FileItem>,
        private val onPhotoClick: () -> Unit
    ) : RecyclerView.Adapter<PhotoPagerAdapter.PhotoViewHolder>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PhotoViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_fullscreen_photo, parent, false)
            return PhotoViewHolder(view)
        }

        override fun onBindViewHolder(holder: PhotoViewHolder, position: Int) {
            holder.bind(items[position], onPhotoClick)
        }

        override fun getItemCount(): Int = items.size

        override fun onViewRecycled(holder: PhotoViewHolder) {
            super.onViewRecycled(holder)
            holder.resetZoom()
        }

        class PhotoViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val ivPhoto: ZoomableImageView = itemView.findViewById(R.id.iv_photo)

            fun bind(item: FileItem, onPhotoClick: () -> Unit) {
                ivPhoto.resetZoom()
                ivPhoto.load(item.uri) {
                    crossfade(true)
                    placeholder(R.drawable.ic_photos)
                    error(R.drawable.ic_photos)
                }
                ivPhoto.onSingleTap = onPhotoClick
            }

            fun resetZoom() {
                ivPhoto.resetZoom()
            }
        }
    }
}
