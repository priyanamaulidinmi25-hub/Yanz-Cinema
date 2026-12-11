package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.camera.ui.CameraScreen
import com.example.camera.ui.CameraViewModel
import com.example.ui.theme.XiaoYanzCinemaTheme

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
    )
    setContent {
      XiaoYanzCinemaTheme {
        val viewModel: CameraViewModel = viewModel()
        CameraScreen(viewModel = viewModel)
      }
    }
  }
}
