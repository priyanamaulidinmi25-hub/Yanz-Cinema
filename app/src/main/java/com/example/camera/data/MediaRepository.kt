package com.example.camera.data

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import com.example.camera.model.GalleryItem
import com.example.camera.model.SaveFolderOption
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Handles scoped MediaStore saving (Pictures/XiaoYanzCinema, Movies/XiaoYanzCinema, or DCIM/XiaoYanzCinema),
 * optional EXIF GPS metadata, and in-app gallery / Motion Photo MP4 extraction without broad storage permissions.
 */
object MediaRepository {

  private fun timestampName(prefix: String): String {
    val fmt = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)
    return "${prefix}_${fmt.format(Date())}"
  }

  fun getBestLocationIfPermitted(context: Context, enabled: Boolean): Location? {
    if (!enabled) return null
    val hasCoarse =
      ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED
    val hasFine =
      ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED
    if (!hasCoarse && !hasFine) return null

    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
    return providers.firstNotNullOfOrNull { provider ->
      runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
    }
  }

  fun buildPhotoContentValues(
    prefix: String,
    folder: SaveFolderOption,
    mimeType: String = "image/jpeg",
    extension: String = "jpg",
  ): ContentValues {
    val name = "${timestampName(prefix)}.$extension"
    return ContentValues().apply {
      put(MediaStore.MediaColumns.DISPLAY_NAME, name)
      put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
      put(MediaStore.MediaColumns.RELATIVE_PATH, folder.relativePictures)
    }
  }

  fun buildVideoContentValues(
    prefix: String,
    folder: SaveFolderOption,
  ): ContentValues {
    val name = "${timestampName(prefix)}.mp4"
    return ContentValues().apply {
      put(MediaStore.MediaColumns.DISPLAY_NAME, name)
      put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
      put(MediaStore.MediaColumns.RELATIVE_PATH, folder.relativeMovies)
    }
  }

  suspend fun saveBytesToMediaStore(
    context: Context,
    bytes: ByteArray,
    prefix: String,
    folder: SaveFolderOption,
    location: Location? = null,
    mimeType: String = "image/jpeg",
    extension: String = "jpg",
  ): Uri? =
    withContext(Dispatchers.IO) {
      val resolver = context.contentResolver
      val values = buildPhotoContentValues(prefix, folder, mimeType, extension)
      val uri =
        resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
      try {
        resolver.openOutputStream(uri)?.use { out ->
          out.write(bytes)
          out.flush()
        }
        if (location != null && mimeType == "image/jpeg") {
          resolver.openFileDescriptor(uri, "rw")?.use { pfd ->
            val exif = ExifInterface(pfd.fileDescriptor)
            exif.setGpsInfo(location)
            exif.saveAttributes()
          }
        }
        uri
      } catch (_: Exception) {
        resolver.delete(uri, null, null)
        null
      }
    }

  suspend fun attachLocationExifIfPossible(
    context: Context,
    uri: Uri,
    location: Location?,
  ) {
    if (location == null) return
    withContext(Dispatchers.IO) {
      runCatching {
        context.contentResolver.openFileDescriptor(uri, "rw")?.use { pfd ->
          val exif = ExifInterface(pfd.fileDescriptor)
          exif.setGpsInfo(location)
          exif.saveAttributes()
        }
      }
    }
  }

  suspend fun loadGalleryItems(context: Context): List<GalleryItem> =
    withContext(Dispatchers.IO) {
      val resolver = context.contentResolver
      val items = mutableListOf<GalleryItem>()

      queryCollection(
        resolver = resolver,
        contentUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        isVideo = false,
        out = items,
      )
      queryCollection(
        resolver = resolver,
        contentUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
        isVideo = true,
        out = items,
      )

      items.sortedByDescending { it.dateAddedSeconds }
    }

  private fun queryCollection(
    resolver: ContentResolver,
    contentUri: Uri,
    isVideo: Boolean,
    out: MutableList<GalleryItem>,
  ) {
    val projection =
      arrayOf(
        MediaStore.MediaColumns._ID,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.MIME_TYPE,
        MediaStore.MediaColumns.DATE_ADDED,
        MediaStore.MediaColumns.RELATIVE_PATH,
      )
    val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
    val selectionArgs = arrayOf("%XiaoYanzCinema%")
    val sortOrder = "${MediaStore.MediaColumns.DATE_ADDED} DESC"

    runCatching {
      resolver.query(contentUri, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
        val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
        val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
        val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
        val dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)

        while (cursor.moveToNext()) {
          val id = cursor.getLong(idCol)
          val name = cursor.getString(nameCol) ?: "Media"
          val mime = cursor.getString(mimeCol) ?: if (isVideo) "video/mp4" else "image/jpeg"
          val dateAdded = cursor.getLong(dateCol)
          val itemUri = ContentUris.withAppendedId(contentUri, id)
          val isMotion = !isVideo && name.startsWith("IMG_LIVE_")

          out.add(
            GalleryItem(
              id = id,
              uri = itemUri,
              displayName = name,
              mimeType = mime,
              isVideo = isVideo,
              isMotionPhoto = isMotion,
              dateAddedSeconds = dateAdded,
            )
          )
        }
      }
    }
  }

  /**
   * Extracts the embedded MP4 tail from a Motion Photo JPEG into a temporary cache file
   * so the in-app Gallery can play it smoothly on long-press.
   */
  suspend fun extractMotionPhotoClip(context: Context, imageUri: Uri): File? =
    withContext(Dispatchers.IO) {
      runCatching {
        val bytes =
          context.contentResolver.openInputStream(imageUri)?.use { it.readBytes() }
            ?: return@runCatching null

        // Locate MP4 'ftyp' box header (4-byte size + 'f','t','y','p') after JPEG content
        val marker = byteArrayOf('f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte())
        var ftypIndex = -1
        for (i in 4 until bytes.size - 8) {
          if (
            bytes[i] == marker[0] &&
              bytes[i + 1] == marker[1] &&
              bytes[i + 2] == marker[2] &&
              bytes[i + 3] == marker[3]
          ) {
            ftypIndex = i - 4
            break
          }
        }
        if (ftypIndex <= 0) return@runCatching null

        val outFile = File(context.cacheDir, "motion_play_${imageUri.lastPathSegment ?: "clip"}.mp4")
        FileOutputStream(outFile).use { fos ->
          fos.write(bytes, ftypIndex, bytes.size - ftypIndex)
        }
        outFile
      }.getOrNull()
    }
}
