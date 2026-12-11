package com.example.camera.model

import android.net.Uri

data class GalleryItem(
  val id: Long,
  val uri: Uri,
  val displayName: String,
  val mimeType: String,
  val isVideo: Boolean,
  val isMotionPhoto: Boolean,
  val liveClipUri: Uri? = null,
  val dateAddedSeconds: Long,
)
