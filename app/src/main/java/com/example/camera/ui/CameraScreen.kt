package com.example.camera.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.MotionPhotosOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.camera.model.CameraMode
import com.example.camera.model.FlashModeOption
import com.example.camera.ui.components.BokehControlsPanel
import com.example.camera.ui.components.GridOverlayCanvas
import com.example.camera.ui.components.HorizonLevelIndicator
import com.example.camera.ui.components.LiquidGlassPill
import com.example.camera.ui.components.LiquidGlassShutterButton
import com.example.camera.ui.components.LiquidGlassSurface
import com.example.camera.ui.components.ProControlsPanel
import com.example.camera.ui.components.ProHistogramCard
import com.example.camera.ui.components.TapFocusRing
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.RecordCrimson
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun CameraScreen(viewModel: CameraViewModel) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current

  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val settings by viewModel.settings.collectAsStateWithLifecycle()
  val liveBufferedSec by viewModel.livePhotoBufferedSec.collectAsStateWithLifecycle()
  val horizonRoll by viewModel.horizonRollDegrees.collectAsStateWithLifecycle()

  var hasCameraPermission by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
    )
  }
  var hasAudioPermission by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    )
  }

  val permissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
      hasCameraPermission = res[Manifest.permission.CAMERA] == true || hasCameraPermission
      hasAudioPermission = res[Manifest.permission.RECORD_AUDIO] == true || hasAudioPermission
    }

  LaunchedEffect(Unit) {
    if (!hasCameraPermission) {
      permissionLauncher.launch(
        arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
      )
    }
  }

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_RESUME -> viewModel.sensorLevelMonitor.start()
        Lifecycle.Event.ON_PAUSE -> viewModel.sensorLevelMonitor.stop()
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
      viewModel.sensorLevelMonitor.stop()
    }
  }

  if (!hasCameraPermission) {
    PermissionRequiredView(
      onRequestPermission = {
        permissionLauncher.launch(
          arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        )
      }
    )
    return
  }

  val previewView = remember {
    PreviewView(context).apply {
      implementationMode = PreviewView.ImplementationMode.COMPATIBLE
      scaleType = PreviewView.ScaleType.FILL_CENTER
    }
  }

  LaunchedEffect(hasCameraPermission, lifecycleOwner) {
    if (hasCameraPermission) {
      viewModel.bindCamera(lifecycleOwner, previewView)
    }
  }

  Box(modifier = Modifier.fillMaxSize().background(ObsidianBlack)) {
    // Full-screen Camera Preview with Tap-to-Focus, Pinch-to-Zoom, and Vertical-Drag EV
    AndroidView(
      factory = { previewView },
      modifier =
        Modifier.fillMaxSize()
          .pointerInput(uiState.currentMode, uiState.zoomRatio) {
            detectTransformGestures { _, _, zoomChange, _ ->
              if (zoomChange != 1f) {
                viewModel.setZoom(uiState.zoomRatio * zoomChange)
              }
            }
          }
          .pointerInput(uiState.currentMode) {
            detectTapGestures { offset ->
              viewModel.onTapPreview(previewView, offset.x, offset.y)
            }
          }
          .pointerInput(Unit) {
            detectVerticalDragGestures { _, dragAmount ->
              if (kotlin.math.abs(dragAmount) > 8f) {
                viewModel.adjustExposureBySwipe(-dragAmount / 48f)
              }
            }
          },
    )

    // Subtle top/bottom vignette for optical readability
    Box(
      modifier =
        Modifier.fillMaxSize()
          .background(
            Brush.verticalGradient(
              colors =
                listOf(
                  Color(0x6606080D),
                  Color.Transparent,
                  Color.Transparent,
                  Color(0x9906080D),
                )
            )
          )
    )

    // Composition Grid Overlay
    GridOverlayCanvas(option = settings.gridOverlay)

    // Horizon Level Indicator
    if (settings.showHorizonLevel) {
      HorizonLevelIndicator(
        rollDegrees = horizonRoll,
        modifier = Modifier.align(Alignment.Center),
      )
    }

    // Animated Tap-to-Focus / Rack-Focus Ring
    TapFocusRing(
      focusRing = uiState.focusRing,
      isBokehMode = uiState.currentMode.usesBokehPipeline,
    )

    // Countdown Overlay
    AnimatedVisibility(
      visible = uiState.timerCountdown > 0,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier.align(Alignment.Center),
    ) {
      LiquidGlassSurface(shape = CircleShape, contentPadding = 28.dp) {
        Text(
          text = "${uiState.timerCountdown}",
          style = MaterialTheme.typography.displayLarge,
          color = CinemaAmber,
        )
      }
    }

    // Main HUD Overlay respecting Safe Areas (notch & bottom navigation bar)
    Column(
      modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
      verticalArrangement = Arrangement.SpaceBetween,
    ) {
      // TOP BAR: Flash, Sensor Telemetry Pill, Timer, Settings
      Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          LiquidGlassPill(
            onClick = { viewModel.cycleFlashMode() },
            testTag = "flash_button",
            isActive = settings.flashMode != FlashModeOption.OFF,
          ) {
            Icon(
              imageVector =
                when (settings.flashMode) {
                  FlashModeOption.OFF -> Icons.Rounded.FlashOff
                  FlashModeOption.AUTO -> Icons.Rounded.FlashAuto
                  FlashModeOption.ON -> Icons.Rounded.FlashOn
                  FlashModeOption.TORCH -> Icons.Rounded.FlashlightOn
                },
              contentDescription = "Mode flash ${settings.flashMode.label}",
              tint = if (settings.flashMode == FlashModeOption.OFF) TextSecondary else CinemaAmber,
            )
          }

          // Center Telemetry / Recording / Live Photo Capsule
          LiquidGlassSurface(
            shape = CircleShape,
            contentPadding = 10.dp,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              if (uiState.isRecording) {
                Box(
                  modifier = Modifier.size(10.dp).clip(CircleShape).background(RecordCrimson)
                )
                val mm = uiState.recordingSeconds / 60
                val ss = uiState.recordingSeconds % 60
                Text(
                  text = String.format("%02d:%02d", mm, ss),
                  style = MaterialTheme.typography.labelMedium,
                  color = RecordCrimson,
                )
              } else if (uiState.currentMode == CameraMode.LIVE_PHOTO) {
                Icon(
                  imageVector = Icons.Rounded.MotionPhotosOn,
                  contentDescription = null,
                  tint = CinemaAmber,
                  modifier = Modifier.size(16.dp),
                )
                Text(
                  text = String.format("LIVE · %.1fs buffer", liveBufferedSec),
                  style = MaterialTheme.typography.labelSmall,
                  color = CinemaAmber,
                )
              } else {
                Text(
                  text =
                    when (uiState.currentMode) {
                      CameraMode.VIDEO ->
                        "${settings.videoResolution.name.replace("UHD_4K", "4K").replace("FHD_1080P", "1080p").replace("HD_720P", "720p")} · ${settings.videoFps.fps}fps"
                      CameraMode.CINEMATIC -> "CINEMA 1080p30 · AI BOKEH"
                      else -> "ID ${uiState.capabilities.cameraId} · ${uiState.capabilities.hardwareLevelLabel}"
                    },
                  style = MaterialTheme.typography.labelSmall,
                  color = TextPrimary,
                )
              }
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!uiState.currentMode.isVideoMode) {
              LiquidGlassPill(
                onClick = { viewModel.cycleTimerMode() },
                testTag = "timer_button",
                isActive = settings.timerDuration.seconds > 0,
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Timer,
                    contentDescription = "Timer ${settings.timerDuration.label}",
                    tint =
                      if (settings.timerDuration.seconds > 0) CinemaAmber else TextSecondary,
                    modifier = Modifier.size(18.dp),
                  )
                  if (settings.timerDuration.seconds > 0) {
                    Text(
                      text = "${settings.timerDuration.seconds}s",
                      style = MaterialTheme.typography.labelSmall,
                      color = CinemaAmber,
                    )
                  }
                }
              }
            }

            LiquidGlassPill(
              onClick = { viewModel.openSettings(true) },
              testTag = "settings_button",
            ) {
              Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = "Pengaturan",
                tint = TextPrimary,
              )
            }
          }
        }

        // Pro Histogram or EV Banner
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.Top,
        ) {
          if (uiState.currentMode == CameraMode.PRO && settings.showProHistogram) {
            ProHistogramCard(histogram = uiState.histogram)
          } else {
            Spacer(modifier = Modifier.size(1.dp))
          }

          AnimatedVisibility(visible = uiState.evBannerText != null || uiState.statusToast != null) {
            LiquidGlassSurface(shape = CircleShape, contentPadding = 10.dp) {
              Text(
                text = uiState.evBannerText ?: uiState.statusToast.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = CinemaAmber,
              )
            }
          }
        }
      }

      // BOTTOM CONTROLS DOCK
      Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        // Contextual Pro or Bokeh Panel
        AnimatedVisibility(
          visible = uiState.currentMode == CameraMode.PRO,
          enter = fadeIn() + slideInVertically { it / 3 },
          exit = fadeOut() + slideOutVertically { it / 3 },
        ) {
          ProControlsPanel(
            proState = uiState.proState,
            capabilities = uiState.capabilities,
            onSelectTab = viewModel::selectProTab,
            onUpdateIso = viewModel::updateProIso,
            onUpdateShutter = viewModel::updateProShutter,
            onUpdateWb = viewModel::updateProWb,
            onUpdateFocus = viewModel::updateProFocus,
            onUpdateEv = viewModel::updateProEv,
            onToggleFormat = viewModel::toggleProOutputFormat,
          )
        }

        AnimatedVisibility(
          visible = uiState.currentMode.usesBokehPipeline,
          enter = fadeIn() + slideInVertically { it / 3 },
          exit = fadeOut() + slideOutVertically { it / 3 },
        ) {
          BokehControlsPanel(
            blurStrength = uiState.bokehBlurStrength,
            isCinematic = uiState.currentMode == CameraMode.CINEMATIC,
            onBlurStrengthChanged = viewModel::updateBokehStrength,
          )
        }

        // Digital Zoom Pill Bar (1x, 2x, 5x from main ID 0 sensor)
        LiquidGlassSurface(
          shape = CircleShape,
          contentPadding = 4.dp,
        ) {
          Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            val presets = listOf(1.0f, 2.0f, 5.0f).filter { it <= uiState.capabilities.maxZoomRatio }
            presets.forEach { preset ->
              val isNear = kotlin.math.abs(uiState.zoomRatio - preset) < 0.25f
              val scale by
                animateFloatAsState(
                  targetValue = if (isNear) 1.08f else 1.0f,
                  animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
                  label = "zoomPill",
                )
              Box(
                modifier =
                  Modifier.size(44.dp)
                    .graphicsLayer {
                      scaleX = scale
                      scaleY = scale
                    }
                    .clip(CircleShape)
                    .background(if (isNear) CinemaAmber.copy(alpha = 0.25f) else Color.Transparent)
                    .clickable { viewModel.setZoom(preset) },
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text =
                    if (isNear && uiState.zoomRatio != preset)
                      String.format("%.1fx", uiState.zoomRatio)
                    else "${preset.toInt()}x",
                  style = MaterialTheme.typography.labelSmall,
                  color = if (isNear) CinemaAmber else TextPrimary,
                )
              }
            }
          }
        }

        // Horizontal Mode Selector Strip
        LiquidGlassSurface(
          modifier = Modifier.padding(horizontal = 16.dp),
          shape = CircleShape,
          contentPadding = 4.dp,
        ) {
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            CameraMode.entries.forEach { mode ->
              val selected = mode == uiState.currentMode
              val activeColor =
                if (mode.usesBokehPipeline) OpticalCyan else CinemaAmber
              Box(
                modifier =
                  Modifier.testTag("mode_${mode.name.lowercase()}")
                    .clip(CircleShape)
                    .background(
                      if (selected) activeColor.copy(alpha = 0.24f) else Color.Transparent
                    )
                    .clickable(enabled = !uiState.isRecording) { viewModel.selectMode(mode) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = mode.label,
                  style = MaterialTheme.typography.labelLarge,
                  color = if (selected) activeColor else TextSecondary,
                )
              }
            }
          }
        }

        // Bottom Capture Dock: Gallery Thumbnail | Big Liquid Glass Shutter | Mode Info Pill
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          // Gallery Thumbnail
          Box(
            modifier =
              Modifier.testTag("gallery_button")
                .size(56.dp)
                .clip(CircleShape)
                .background(Color(0x44FFFFFF))
                .border(1.5.dp, Color.White.copy(alpha = 0.55f), CircleShape)
                .clickable { viewModel.openGallery(true) },
            contentAlignment = Alignment.Center,
          ) {
            if (uiState.latestThumbnailUri != null) {
              AsyncImage(
                model = uiState.latestThumbnailUri,
                contentDescription = "Buka galeri",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
              )
            } else {
              Icon(
                imageVector = Icons.Rounded.PhotoLibrary,
                contentDescription = "Buka galeri",
                tint = TextPrimary,
              )
            }
          }

          LiquidGlassShutterButton(
            mode = uiState.currentMode,
            isRecording = uiState.isRecording,
            isCapturing = uiState.isCapturing,
            onClick = { viewModel.onShutterClicked(hasAudioPermission) },
          )

          // Right Pill: Lens Telemetry / Zoom Readout
          LiquidGlassSurface(
            modifier = Modifier.size(56.dp),
            shape = CircleShape,
            contentPadding = 6.dp,
          ) {
            Column(
              modifier = Modifier.fillMaxSize(),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.Center,
            ) {
              Text(
                text = String.format("%.1fx", uiState.zoomRatio),
                style = MaterialTheme.typography.labelMedium,
                color = CinemaAmber,
              )
              Text(
                text = "24mm",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
              )
            }
          }
        }
      }
    }

    // Settings Modal Sheet
    if (uiState.showSettings) {
      SettingsSheet(
        settings = settings,
        capabilities = uiState.capabilities,
        onUpdateSettings = viewModel::updateSettings,
        onDismiss = { viewModel.openSettings(false) },
      )
    }

    // In-App Gallery Screen
    AnimatedVisibility(
      visible = uiState.showGallery,
      enter = fadeIn() + slideInVertically { it / 6 },
      exit = fadeOut() + slideOutVertically { it / 6 },
    ) {
      GalleryScreen(
        items = uiState.galleryItems,
        onExtractMotionClip = viewModel::extractMotionPhotoClip,
        onClose = { viewModel.openGallery(false) },
      )
    }
  }
}

@Composable
private fun PermissionRequiredView(onRequestPermission: () -> Unit) {
  Box(
    modifier = Modifier.fillMaxSize().background(ObsidianBlack).padding(24.dp),
    contentAlignment = Alignment.Center,
  ) {
    LiquidGlassSurface(
      shape = RoundedCornerShape(30.dp),
      contentPadding = 24.dp,
    ) {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.CameraAlt,
          contentDescription = null,
          tint = CinemaAmber,
          modifier = Modifier.size(52.dp),
        )
        Text(
          text = "Akses Kamera & Mikrofon Diperlukan",
          style = MaterialTheme.typography.titleLarge,
          color = TextPrimary,
        )
        Text(
          text =
            "XiaoYanz Cinema mengakses sensor belakang utama (ID 0) dan mikrofon untuk memotret, merekam video 4K, dan efek bokeh AI.",
          style = MaterialTheme.typography.bodyMedium,
          color = TextSecondary,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Button(
          onClick = onRequestPermission,
          colors = ButtonDefaults.buttonColors(containerColor = CinemaAmber, contentColor = ObsidianBlack),
          modifier = Modifier.fillMaxWidth().testTag("grant_permission_button"),
        ) {
          Text(text = "Izinkan Akses Kamera", style = MaterialTheme.typography.labelLarge)
        }
      }
    }
  }
}
