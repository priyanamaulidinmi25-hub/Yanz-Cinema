package com.example.camera.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.camera.model.CameraSettings
import com.example.camera.model.FlashModeOption
import com.example.camera.model.GridOverlayOption
import com.example.camera.model.PhotoResolutionOption
import com.example.camera.model.SaveFolderOption
import com.example.camera.model.TimerDurationOption
import com.example.camera.model.VideoFpsOption
import com.example.camera.model.VideoResolutionOption
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by
  preferencesDataStore(name = "xiaoyanz_cinema_settings")

class SettingsRepository(private val context: Context) {

  private object Keys {
    val PHOTO_RES = stringPreferencesKey("photo_res")
    val VIDEO_RES = stringPreferencesKey("video_res")
    val VIDEO_FPS = intPreferencesKey("video_fps")
    val VIDEO_STAB = booleanPreferencesKey("video_stab")
    val GRID = stringPreferencesKey("grid_overlay")
    val HORIZON = booleanPreferencesKey("horizon_level")
    val FLASH = stringPreferencesKey("flash_mode")
    val TIMER = intPreferencesKey("timer_sec")
    val LOCATION = booleanPreferencesKey("location_tag")
    val SAVE_FOLDER = stringPreferencesKey("save_folder")
    val JPEG_QUALITY = intPreferencesKey("jpeg_quality")
    val PRO_HISTOGRAM = booleanPreferencesKey("pro_histogram")
  }

  val settingsFlow: Flow<CameraSettings> =
    context.settingsDataStore.data.map { prefs ->
      CameraSettings(
        photoResolution =
          prefs[Keys.PHOTO_RES]?.let { runCatching { PhotoResolutionOption.valueOf(it) }.getOrNull() }
            ?: PhotoResolutionOption.MAX_SENSOR,
        videoResolution =
          prefs[Keys.VIDEO_RES]?.let { runCatching { VideoResolutionOption.valueOf(it) }.getOrNull() }
            ?: VideoResolutionOption.UHD_4K,
        videoFps =
          VideoFpsOption.entries.firstOrNull { it.fps == prefs[Keys.VIDEO_FPS] }
            ?: VideoFpsOption.FPS_30,
        videoStabilization = prefs[Keys.VIDEO_STAB] ?: true,
        gridOverlay =
          prefs[Keys.GRID]?.let { runCatching { GridOverlayOption.valueOf(it) }.getOrNull() }
            ?: GridOverlayOption.RULE_OF_THIRDS,
        showHorizonLevel = prefs[Keys.HORIZON] ?: true,
        flashMode =
          prefs[Keys.FLASH]?.let { runCatching { FlashModeOption.valueOf(it) }.getOrNull() }
            ?: FlashModeOption.AUTO,
        timerDuration =
          TimerDurationOption.entries.firstOrNull { it.seconds == prefs[Keys.TIMER] }
            ?: TimerDurationOption.OFF,
        locationTagging = prefs[Keys.LOCATION] ?: false,
        saveFolder =
          prefs[Keys.SAVE_FOLDER]?.let { runCatching { SaveFolderOption.valueOf(it) }.getOrNull() }
            ?: SaveFolderOption.XIAOYANZ,
        jpegQuality = (prefs[Keys.JPEG_QUALITY] ?: 95).coerceIn(70, 100),
        showProHistogram = prefs[Keys.PRO_HISTOGRAM] ?: true,
      )
    }

  suspend fun updateSettings(transform: (CameraSettings) -> CameraSettings) {
    context.settingsDataStore.edit { prefs ->
      val current =
        CameraSettings(
          photoResolution =
            prefs[Keys.PHOTO_RES]?.let {
              runCatching { PhotoResolutionOption.valueOf(it) }.getOrNull()
            } ?: PhotoResolutionOption.MAX_SENSOR,
          videoResolution =
            prefs[Keys.VIDEO_RES]?.let {
              runCatching { VideoResolutionOption.valueOf(it) }.getOrNull()
            } ?: VideoResolutionOption.UHD_4K,
          videoFps =
            VideoFpsOption.entries.firstOrNull { it.fps == prefs[Keys.VIDEO_FPS] }
              ?: VideoFpsOption.FPS_30,
          videoStabilization = prefs[Keys.VIDEO_STAB] ?: true,
          gridOverlay =
            prefs[Keys.GRID]?.let { runCatching { GridOverlayOption.valueOf(it) }.getOrNull() }
              ?: GridOverlayOption.RULE_OF_THIRDS,
          showHorizonLevel = prefs[Keys.HORIZON] ?: true,
          flashMode =
            prefs[Keys.FLASH]?.let { runCatching { FlashModeOption.valueOf(it) }.getOrNull() }
              ?: FlashModeOption.AUTO,
          timerDuration =
            TimerDurationOption.entries.firstOrNull { it.seconds == prefs[Keys.TIMER] }
              ?: TimerDurationOption.OFF,
          locationTagging = prefs[Keys.LOCATION] ?: false,
          saveFolder =
            prefs[Keys.SAVE_FOLDER]?.let {
              runCatching { SaveFolderOption.valueOf(it) }.getOrNull()
            } ?: SaveFolderOption.XIAOYANZ,
          jpegQuality = (prefs[Keys.JPEG_QUALITY] ?: 95).coerceIn(70, 100),
          showProHistogram = prefs[Keys.PRO_HISTOGRAM] ?: true,
        )
      val next = transform(current)
      prefs[Keys.PHOTO_RES] = next.photoResolution.name
      prefs[Keys.VIDEO_RES] = next.videoResolution.name
      prefs[Keys.VIDEO_FPS] = next.videoFps.fps
      prefs[Keys.VIDEO_STAB] = next.videoStabilization
      prefs[Keys.GRID] = next.gridOverlay.name
      prefs[Keys.HORIZON] = next.showHorizonLevel
      prefs[Keys.FLASH] = next.flashMode.name
      prefs[Keys.TIMER] = next.timerDuration.seconds
      prefs[Keys.LOCATION] = next.locationTagging
      prefs[Keys.SAVE_FOLDER] = next.saveFolder.name
      prefs[Keys.JPEG_QUALITY] = next.jpegQuality
      prefs[Keys.PRO_HISTOGRAM] = next.showProHistogram
    }
  }
}
