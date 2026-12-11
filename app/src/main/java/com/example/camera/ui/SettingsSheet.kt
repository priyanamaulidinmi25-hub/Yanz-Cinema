package com.example.camera.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.camera.model.CameraSettings
import com.example.camera.model.DeviceCapabilities
import com.example.camera.model.FlashModeOption
import com.example.camera.model.GridOverlayOption
import com.example.camera.model.PhotoResolutionOption
import com.example.camera.model.SaveFolderOption
import com.example.camera.model.TimerDurationOption
import com.example.camera.model.VideoFpsOption
import com.example.camera.model.VideoResolutionOption
import com.example.camera.ui.components.LiquidGlassPill
import com.example.camera.ui.components.LiquidGlassSurface
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.DeepSlate
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsSheet(
  settings: CameraSettings,
  capabilities: DeviceCapabilities,
  onUpdateSettings: ((CameraSettings) -> CameraSettings, Boolean) -> Unit,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

  val locationLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
      val granted =
        result[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
          result[Manifest.permission.ACCESS_FINE_LOCATION] == true
      onUpdateSettings({ it.copy(locationTagging = granted) }, false)
    }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = DeepSlate.copy(alpha = 0.96f),
    contentColor = TextPrimary,
  ) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 20.dp)
          .navigationBarsPadding(),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(text = "Pengaturan Kamera", style = MaterialTheme.typography.titleLarge)
        IconButton(onClick = onDismiss, modifier = Modifier.testTag("close_settings_button")) {
          Icon(Icons.Rounded.Close, contentDescription = "Tutup pengaturan", tint = TextPrimary)
        }
      }

      // Honest Hardware Capability Card for Oppo Find X3 Pro CPH2173
      LiquidGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        contentPadding = 14.dp,
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            text = "DIAGNOSTIK SENSOR · ID ${capabilities.cameraId} (${capabilities.hardwareLevelLabel})",
            style = MaterialTheme.typography.labelSmall,
            color = OpticalCyan,
          )
          Text(
            text = capabilities.modelName,
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
          )
          Text(
            text =
              "Output Foto: ${capabilities.maxPhotoMpLabel} · RAW DNG: ${if (capabilities.isRawSupported) "Didukung" else "Tidak diekspos HAL"} · Depth Hardware: ${if (capabilities.hasDepthSensor) "Ada" else "Tidak ada (AI Segmentasi)"}",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
          )
        }
      }

      SettingSectionTitle("Resolusi & Frame Rate")
      SettingChipGroup(
        title = "Resolusi Foto",
        options = PhotoResolutionOption.entries,
        selected = settings.photoResolution,
        labelOf = { it.label },
        onSelect = { opt -> onUpdateSettings({ it.copy(photoResolution = opt) }, true) },
      )

      SettingChipGroup(
        title = "Resolusi Video",
        options = VideoResolutionOption.entries,
        selected = settings.videoResolution,
        labelOf = { it.label },
        onSelect = { opt -> onUpdateSettings({ it.copy(videoResolution = opt) }, true) },
      )

      SettingChipGroup(
        title = "Frame Rate Video",
        options = VideoFpsOption.entries,
        selected = settings.videoFps,
        labelOf = { it.label },
        onSelect = { opt -> onUpdateSettings({ it.copy(videoFps = opt) }, true) },
      )

      SettingSwitchRow(
        title = "Stabilisasi Video (EIS)",
        subtitle = "Aktif pada mode Video standar bila didukung HAL",
        checked = settings.videoStabilization,
        onCheckedChange = { v -> onUpdateSettings({ it.copy(videoStabilization = v) }, true) },
      )

      HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
      SettingSectionTitle("Komposisi & Alat Bantu")

      SettingChipGroup(
        title = "Grid Komposisi",
        options = GridOverlayOption.entries,
        selected = settings.gridOverlay,
        labelOf = { it.label },
        onSelect = { opt -> onUpdateSettings({ it.copy(gridOverlay = opt) }, false) },
      )

      SettingSwitchRow(
        title = "Indikator Level Horizon",
        subtitle = "Garis kemiringan real-time berbasis sensor gravitasi",
        checked = settings.showHorizonLevel,
        onCheckedChange = { v -> onUpdateSettings({ it.copy(showHorizonLevel = v) }, false) },
      )

      SettingSwitchRow(
        title = "Histogram RGB Mode Pro",
        subtitle = "Tampilkan grafik pencahayaan langsung pada mode Pro",
        checked = settings.showProHistogram,
        onCheckedChange = { v -> onUpdateSettings({ it.copy(showProHistogram = v) }, true) },
      )

      SettingChipGroup(
        title = "Mode Flash Default",
        options = FlashModeOption.entries,
        selected = settings.flashMode,
        labelOf = { it.label },
        onSelect = { opt -> onUpdateSettings({ it.copy(flashMode = opt) }, false) },
      )

      SettingChipGroup(
        title = "Timer Rana",
        options = TimerDurationOption.entries,
        selected = settings.timerDuration,
        labelOf = { it.label },
        onSelect = { opt -> onUpdateSettings({ it.copy(timerDuration = opt) }, false) },
      )

      HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
      SettingSectionTitle("Penyimpanan & Kualitas")

      SettingChipGroup(
        title = "Folder Simpan",
        options = SaveFolderOption.entries,
        selected = settings.saveFolder,
        labelOf = { it.label },
        onSelect = { opt -> onUpdateSettings({ it.copy(saveFolder = opt) }, false) },
      )

      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(text = "Kualitas JPEG", style = MaterialTheme.typography.bodyLarge)
          Text(
            text = "${settings.jpegQuality}%",
            style = MaterialTheme.typography.labelMedium,
            color = CinemaAmber,
          )
        }
        Slider(
          value = settings.jpegQuality.toFloat(),
          onValueChange = { q ->
            onUpdateSettings({ it.copy(jpegQuality = q.roundToInt().coerceIn(75, 100)) }, false)
          },
          onValueChangeFinished = {
            onUpdateSettings({ it }, true)
          },
          valueRange = 75f..100f,
          colors =
            SliderDefaults.colors(
              thumbColor = CinemaAmber,
              activeTrackColor = CinemaAmber,
              inactiveTrackColor = TextMuted.copy(alpha = 0.35f),
            ),
        )
      }

      SettingSwitchRow(
        title = "Tag Lokasi GPS",
        subtitle = "Sematkan koordinat ke metadata EXIF foto",
        checked = settings.locationTagging,
        onCheckedChange = { enabled ->
          if (enabled) {
            val hasCoarse =
              ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
            if (hasCoarse) {
              onUpdateSettings({ it.copy(locationTagging = true) }, false)
            } else {
              locationLauncher.launch(
                arrayOf(
                  Manifest.permission.ACCESS_COARSE_LOCATION,
                  Manifest.permission.ACCESS_FINE_LOCATION,
                )
              )
            }
          } else {
            onUpdateSettings({ it.copy(locationTagging = false) }, false)
          }
        },
      )

      Spacer(modifier = Modifier.height(20.dp))
    }
  }
}

@Composable
private fun SettingSectionTitle(text: String) {
  Text(
    text = text.uppercase(),
    style = MaterialTheme.typography.labelSmall,
    color = CinemaAmber,
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> SettingChipGroup(
  title: String,
  options: List<T>,
  selected: T,
  labelOf: (T) -> String,
  onSelect: (T) -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(text = title, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
    FlowRow(
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      options.forEach { opt ->
        val isSel = opt == selected
        LiquidGlassPill(
          onClick = { onSelect(opt) },
          isActive = isSel,
          activeColor = CinemaAmber,
          contentPadding = 10.dp,
        ) {
          Text(
            text = labelOf(opt),
            style = MaterialTheme.typography.labelSmall,
            color = if (isSel) CinemaAmber else TextSecondary,
          )
        }
      }
    }
  }
}

@Composable
private fun SettingSwitchRow(
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
      Text(text = title, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
      Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
    }
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      colors =
        SwitchDefaults.colors(
          checkedThumbColor = TextPrimary,
          checkedTrackColor = CinemaAmber,
        ),
    )
  }
}
