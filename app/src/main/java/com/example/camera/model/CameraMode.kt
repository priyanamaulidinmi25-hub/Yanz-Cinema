package com.example.camera.model

enum class CameraMode(
  val label: String,
  val isVideoMode: Boolean,
  val usesBokehPipeline: Boolean,
) {
  LIVE_PHOTO(label = "LIVE", isVideoMode = false, usesBokehPipeline = false),
  PRO(label = "PRO", isVideoMode = false, usesBokehPipeline = false),
  PHOTO(label = "FOTO", isVideoMode = false, usesBokehPipeline = false),
  PORTRAIT(label = "POTRET", isVideoMode = false, usesBokehPipeline = true),
  CINEMATIC(label = "CINEMA", isVideoMode = true, usesBokehPipeline = true),
  VIDEO(label = "VIDEO", isVideoMode = true, usesBokehPipeline = false),
}
