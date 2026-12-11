package com.example.camera.ui

import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MotionPhotosOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.example.camera.model.GalleryItem
import com.example.camera.ui.components.LiquidGlassPill
import com.example.camera.ui.components.LiquidGlassSurface
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.io.File
import kotlinx.coroutines.launch

@Composable
fun GalleryScreen(
  items: List<GalleryItem>,
  onExtractMotionClip: suspend (Uri) -> File?,
  onClose: () -> Unit,
) {
  var selectedItem by remember { mutableStateOf<GalleryItem?>(null) }

  BackHandler {
    if (selectedItem != null) {
      selectedItem = null
    } else {
      onClose()
    }
  }

  Box(
    modifier =
      Modifier.fillMaxSize()
        .background(ObsidianBlack)
        .statusBarsPadding()
        .navigationBarsPadding()
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      // Top bar
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        LiquidGlassPill(
          onClick = {
            if (selectedItem != null) selectedItem = null else onClose()
          },
          testTag = "gallery_back_button",
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = "Kembali",
            tint = TextPrimary,
          )
        }
        Column {
          Text(
            text = selectedItem?.displayName ?: "Galeri XiaoYanz",
            style = MaterialTheme.typography.titleLarge,
            color = TextPrimary,
          )
          Text(
            text =
              if (selectedItem?.isMotionPhoto == true) "Tekan lama foto untuk memutar Live Photo"
              else "${items.size} media tersimpan",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
          )
        }
      }

      if (items.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          LiquidGlassSurface(
            modifier = Modifier.padding(24.dp),
            shape = RoundedCornerShape(28.dp),
            contentPadding = 24.dp,
          ) {
            Column(
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.PhotoLibrary,
                contentDescription = null,
                tint = CinemaAmber,
                modifier = Modifier.size(44.dp),
              )
              Text(
                text = "Belum ada foto atau video",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
              )
              Text(
                text = "Hasil jepretan akan muncul di folder Pictures/XiaoYanzCinema.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
              )
            }
          }
        }
      } else {
        LazyVerticalGrid(
          columns = GridCells.Fixed(3),
          contentPadding = PaddingValues(12.dp),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
          modifier = Modifier.fillMaxSize(),
        ) {
          items(items, key = { it.id }) { item ->
            Box(
              modifier =
                Modifier.aspectRatio(1f)
                  .clip(RoundedCornerShape(14.dp))
                  .background(Color(0xFF121824))
                  .clickable { selectedItem = item }
            ) {
              AsyncImage(
                model = item.uri,
                contentDescription = item.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
              )
              if (item.isVideo) {
                Icon(
                  imageVector = Icons.Rounded.PlayCircle,
                  contentDescription = "Video",
                  tint = TextPrimary,
                  modifier = Modifier.align(Alignment.Center).size(32.dp),
                )
              } else if (item.isMotionPhoto) {
                Icon(
                  imageVector = Icons.Rounded.MotionPhotosOn,
                  contentDescription = "Live Photo",
                  tint = CinemaAmber,
                  modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp),
                )
              }
            }
          }
        }
      }
    }

    // Full-screen viewer overlay with Long-Press Live Photo playback
    AnimatedVisibility(
      visible = selectedItem != null,
      enter = fadeIn(),
      exit = fadeOut(),
    ) {
      selectedItem?.let { item ->
        FullScreenMediaViewer(
          item = item,
          onExtractMotionClip = onExtractMotionClip,
          onClose = { selectedItem = null },
        )
      }
    }
  }
}

@Composable
private fun FullScreenMediaViewer(
  item: GalleryItem,
  onExtractMotionClip: suspend (Uri) -> File?,
  onClose: () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var isPlayingLive by remember(item.id) { mutableStateOf(false) }
  var extractedMotionFile by remember(item.id) { mutableStateOf<File?>(null) }

  DisposableEffect(item.id) {
    onDispose {
      extractedMotionFile = null
    }
  }

  Box(
    modifier = Modifier.fillMaxSize().background(ObsidianBlack.copy(alpha = 0.96f)),
    contentAlignment = Alignment.Center,
  ) {
    if (item.isVideo) {
      AndroidView(
        factory = { ctx ->
          VideoView(ctx).apply {
            setVideoURI(item.uri)
            val controller = MediaController(ctx)
            controller.setAnchorView(this)
            setMediaController(controller)
            setOnPreparedListener { mp ->
              mp.isLooping = true
              start()
            }
          }
        },
        modifier = Modifier.fillMaxSize(),
      )
    } else {
      Box(
        modifier =
          Modifier.fillMaxSize()
            .pointerInput(item.id, item.isMotionPhoto) {
              if (!item.isMotionPhoto) return@pointerInput
              detectTapGestures(
                onLongPress = {
                  scope.launch {
                    val file = extractedMotionFile ?: onExtractMotionClip(item.uri)
                    if (file != null) {
                      extractedMotionFile = file
                      isPlayingLive = true
                    }
                  }
                },
                onPress = {
                  tryAwaitRelease()
                  isPlayingLive = false
                },
              )
            },
        contentAlignment = Alignment.Center,
      ) {
        AsyncImage(
          model = item.uri,
          contentDescription = item.displayName,
          contentScale = ContentScale.Fit,
          modifier = Modifier.fillMaxSize(),
        )

        if (isPlayingLive && extractedMotionFile != null) {
          AndroidView(
            factory = { ctx ->
              VideoView(ctx).apply {
                setVideoPath(extractedMotionFile!!.absolutePath)
                setOnPreparedListener { mp ->
                  mp.isLooping = true
                  start()
                }
              }
            },
            modifier = Modifier.fillMaxSize(),
          )
        }

        if (item.isMotionPhoto) {
          LiquidGlassSurface(
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 72.dp),
            shape = RoundedCornerShape(20.dp),
            contentPadding = 10.dp,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.MotionPhotosOn,
                contentDescription = null,
                tint = if (isPlayingLive) OpticalCyan else CinemaAmber,
                modifier = Modifier.size(16.dp),
              )
              Text(
                text = if (isPlayingLive) "MEMUTAR LIVE PHOTO..." else "LIVE · Tekan lama untuk putar",
                style = MaterialTheme.typography.labelSmall,
                color = if (isPlayingLive) OpticalCyan else TextPrimary,
              )
            }
          }
        }
      }
    }

    LiquidGlassPill(
      onClick = onClose,
      modifier = Modifier.align(Alignment.TopStart).padding(16.dp),
    ) {
      Icon(
        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
        contentDescription = "Tutup tampilan penuh",
        tint = TextPrimary,
      )
    }
  }
}
