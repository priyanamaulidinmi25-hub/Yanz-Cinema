package com.example.camera.ui

import android.app.Application
import android.net.Uri
import androidx.camera.view.PreviewView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import com.example.camera.data.MediaRepository
import com.example.camera.data.SettingsRepository
import com.example.camera.hardware.CameraEngine
import com.example.camera.hardware.SensorLevelMonitor
import com.example.camera.model.CameraMode
import com.example.camera.model.CameraSettings
import com.example.camera.model.DeviceCapabilities
import com.example.camera.model.FlashModeOption
import com.example.camera.model.GalleryItem
import com.example.camera.model.HistogramData
import com.example.camera.model.ProControlTab
import com.example.camera.model.ProControlsState
import com.example.camera.model.ProOutputFormat
import com.example.camera.model.TimerDurationOption
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FocusRingState(
  val x: Float,
  val y: Float,
  val isRackFocusBg: Boolean = false,
  val timestampMs: Long = System.currentTimeMillis(),
)

data class CameraUiState(
  val currentMode: CameraMode = CameraMode.PHOTO,
  val capabilities: DeviceCapabilities = DeviceCapabilities(),
  val zoomRatio: Float = 1.0f,
  val bokehBlurStrength: Float = 0.65f,
  val proState: ProControlsState = ProControlsState(),
  val histogram: HistogramData = HistogramData(),
  val isRecording: Boolean = false,
  val recordingSeconds: Long = 0L,
  val timerCountdown: Int = 0,
  val isCapturing: Boolean = false,
  val focusRing: FocusRingState? = null,
  val evBannerText: String? = null,
  val statusToast: String? = null,
  val latestThumbnailUri: Uri? = null,
  val galleryItems: List<GalleryItem> = emptyList(),
  val showSettings: Boolean = false,
  val showGallery: Boolean = false,
)

class CameraViewModel(application: Application) : AndroidViewModel(application) {
  private val settingsRepo = SettingsRepository(application)
  val sensorLevelMonitor = SensorLevelMonitor(application)

  val settings: StateFlow<CameraSettings> =
    settingsRepo.settingsFlow.stateIn(
      scope = viewModelScope,
      started = SharingStarted.Eagerly,
      initialValue = CameraSettings(),
    )

  private val _uiState = MutableStateFlow(CameraUiState())
  val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

  private var timerJob: Job? = null
  private var toastJob: Job? = null
  private var focusRingJob: Job? = null
  private var evBannerJob: Job? = null

  private var lastPreviewView: PreviewView? = null
  private var lastLifecycleOwner: LifecycleOwner? = null

  val cameraEngine =
    CameraEngine(
      context = application,
      scope = viewModelScope,
      onCapabilitiesDetected = { caps ->
        _uiState.update { it.copy(capabilities = caps) }
      },
      onHistogramUpdated = { hist ->
        _uiState.update { it.copy(histogram = hist) }
      },
      onMediaSaved = { uri, message ->
        _uiState.update { it.copy(latestThumbnailUri = uri, isCapturing = false) }
        showToast(message)
        refreshGallery()
      },
      onRecordingStateChanged = { recording, sec ->
        _uiState.update { it.copy(isRecording = recording, recordingSeconds = sec) }
      },
      onError = { msg ->
        _uiState.update { it.copy(isCapturing = false) }
        showToast(msg)
      },
    )

  val livePhotoBufferedSec: StateFlow<Float> = cameraEngine.livePhotoRingBuffer.bufferedSeconds
  val horizonRollDegrees: StateFlow<Float> = sensorLevelMonitor.rollDegrees

  init {
    refreshGallery()
  }

  fun bindCamera(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
    lastLifecycleOwner = lifecycleOwner
    lastPreviewView = previewView
    val state = _uiState.value
    cameraEngine.bindCamera(
      lifecycleOwner = lifecycleOwner,
      previewView = previewView,
      mode = state.currentMode,
      settings = settings.value,
      proState = state.proState,
      bokehBlurStrength = state.bokehBlurStrength,
    )
  }

  fun rebindCurrentCamera() {
    val owner = lastLifecycleOwner ?: return
    val pv = lastPreviewView ?: return
    bindCamera(owner, pv)
  }

  fun selectMode(mode: CameraMode) {
    if (_uiState.value.isRecording || _uiState.value.currentMode == mode) return
    _uiState.update { it.copy(currentMode = mode, focusRing = null) }
    rebindCurrentCamera()
  }

  fun setZoom(ratio: Float) {
    val caps = _uiState.value.capabilities
    val clamped = ratio.coerceIn(caps.minZoomRatio, caps.maxZoomRatio)
    _uiState.update { it.copy(zoomRatio = clamped) }
    cameraEngine.setZoomRatio(clamped)
  }

  fun onTapPreview(previewView: PreviewView, x: Float, y: Float) {
    val mode = _uiState.value.currentMode
    cameraEngine.tapToFocus(previewView, x, y, mode)
    val isBgRack = cameraEngine.segmentationProcessor.rackFocusConfig.get().focusBackground
    _uiState.update { it.copy(focusRing = FocusRingState(x, y, isBgRack)) }
    focusRingJob?.cancel()
    focusRingJob =
      viewModelScope.launch {
        delay(2200)
        _uiState.update { it.copy(focusRing = null) }
      }
  }

  fun adjustExposureBySwipe(deltaNormalized: Float) {
    val caps = _uiState.value.capabilities
    val currentPro = _uiState.value.proState
    val stepDelta = (deltaNormalized * 8f).toInt()
    if (stepDelta == 0) return
    val nextEv = (currentPro.evSteps + stepDelta).coerceIn(caps.exposureCompensationRange)
    _uiState.update {
      val evVal = nextEv * caps.exposureStepEv
      it.copy(
        proState = currentPro.copy(evSteps = nextEv),
        evBannerText = String.format("EV %+.1f", evVal),
      )
    }
    cameraEngine.setExposureCompensationIndex(nextEv)
    evBannerJob?.cancel()
    evBannerJob =
      viewModelScope.launch {
        delay(1400)
        _uiState.update { it.copy(evBannerText = null) }
      }
  }

  fun updateBokehStrength(strength: Float) {
    val clamped = strength.coerceIn(0f, 1f)
    _uiState.update { it.copy(bokehBlurStrength = clamped) }
    cameraEngine.updateBokehBlur(clamped)
  }

  fun selectProTab(tab: ProControlTab) {
    _uiState.update { it.copy(proState = it.proState.copy(selectedTab = tab)) }
  }

  fun updateProIso(iso: Int, isAuto: Boolean) {
    _uiState.update {
      it.copy(proState = it.proState.copy(iso = iso, isAutoIso = isAuto))
    }
    cameraEngine.applyProControls(_uiState.value.proState)
  }

  fun updateProShutter(shutterNs: Long, isAuto: Boolean) {
    _uiState.update {
      it.copy(proState = it.proState.copy(shutterSpeedNs = shutterNs, isAutoShutter = isAuto))
    }
    cameraEngine.applyProControls(_uiState.value.proState)
  }

  fun updateProWb(kelvin: Int, isAuto: Boolean) {
    _uiState.update {
      it.copy(proState = it.proState.copy(whiteBalanceKelvin = kelvin, isAutoWb = isAuto))
    }
    cameraEngine.applyProControls(_uiState.value.proState)
  }

  fun updateProFocus(diopters: Float, isAuto: Boolean) {
    _uiState.update {
      it.copy(proState = it.proState.copy(focusDistanceDiopters = diopters, isAutoFocus = isAuto))
    }
    cameraEngine.applyProControls(_uiState.value.proState)
  }

  fun updateProEv(steps: Int) {
    val clamped = steps.coerceIn(_uiState.value.capabilities.exposureCompensationRange)
    _uiState.update { it.copy(proState = it.proState.copy(evSteps = clamped)) }
    cameraEngine.applyProControls(_uiState.value.proState)
  }

  fun toggleProOutputFormat() {
    val current = _uiState.value.proState.outputFormat
    val next =
      if (current == ProOutputFormat.JPEG && _uiState.value.capabilities.isRawSupported) {
        ProOutputFormat.RAW_JPEG
      } else {
        ProOutputFormat.JPEG
      }
    if (current == ProOutputFormat.JPEG && !_uiState.value.capabilities.isRawSupported) {
      showToast("RAW DNG tidak diekspos HAL perangkat ini, memakai JPEG kualitas penuh")
    }
    _uiState.update { it.copy(proState = it.proState.copy(outputFormat = next)) }
    if (_uiState.value.capabilities.isRawSupported) {
      rebindCurrentCamera()
    }
  }

  fun cycleFlashMode() {
    val current = settings.value.flashMode
    val entries = FlashModeOption.entries
    val next = entries[(entries.indexOf(current) + 1) % entries.size]
    viewModelScope.launch {
      settingsRepo.updateSettings { it.copy(flashMode = next) }
      cameraEngine.updateFlashMode(next, _uiState.value.currentMode.isVideoMode)
    }
  }

  fun cycleTimerMode() {
    val current = settings.value.timerDuration
    val entries = TimerDurationOption.entries
    val next = entries[(entries.indexOf(current) + 1) % entries.size]
    viewModelScope.launch { settingsRepo.updateSettings { it.copy(timerDuration = next) } }
  }

  fun updateSettings(transform: (CameraSettings) -> CameraSettings, needsRebind: Boolean = false) {
    viewModelScope.launch {
      settingsRepo.updateSettings(transform)
      if (needsRebind) {
        delay(50)
        rebindCurrentCamera()
      }
    }
  }

  fun onShutterClicked(hasAudioPermission: Boolean) {
    val state = _uiState.value
    val cfg = settings.value

    if (state.currentMode.isVideoMode) {
      cameraEngine.toggleVideoRecording(state.currentMode, cfg, hasAudioPermission)
      return
    }

    if (state.isCapturing || state.timerCountdown > 0) {
      timerJob?.cancel()
      _uiState.update { it.copy(timerCountdown = 0) }
      return
    }

    val delaySec = cfg.timerDuration.seconds
    if (delaySec > 0) {
      timerJob =
        viewModelScope.launch {
          for (sec in delaySec downTo 1) {
            _uiState.update { it.copy(timerCountdown = sec) }
            delay(1000)
          }
          _uiState.update { it.copy(timerCountdown = 0, isCapturing = true) }
          cameraEngine.captureStill(
            mode = state.currentMode,
            settings = cfg,
            proState = state.proState,
            bokehBlurStrength = state.bokehBlurStrength,
          )
        }
    } else {
      _uiState.update { it.copy(isCapturing = true) }
      cameraEngine.captureStill(
        mode = state.currentMode,
        settings = cfg,
        proState = state.proState,
        bokehBlurStrength = state.bokehBlurStrength,
      )
    }
  }

  fun openSettings(open: Boolean) {
    _uiState.update { it.copy(showSettings = open) }
  }

  fun openGallery(open: Boolean) {
    if (open) refreshGallery()
    _uiState.update { it.copy(showGallery = open) }
  }

  fun refreshGallery() {
    viewModelScope.launch {
      val items = MediaRepository.loadGalleryItems(getApplication())
      _uiState.update {
        it.copy(
          galleryItems = items,
          latestThumbnailUri = items.firstOrNull()?.uri ?: it.latestThumbnailUri,
        )
      }
    }
  }

  suspend fun extractMotionPhotoClip(uri: Uri): File? =
    MediaRepository.extractMotionPhotoClip(getApplication(), uri)

  fun showToast(msg: String) {
    _uiState.update { it.copy(statusToast = msg) }
    toastJob?.cancel()
    toastJob =
      viewModelScope.launch {
        delay(2400)
        _uiState.update { it.copy(statusToast = null) }
      }
  }

  override fun onCleared() {
    sensorLevelMonitor.stop()
    cameraEngine.release()
    super.onCleared()
  }
}
