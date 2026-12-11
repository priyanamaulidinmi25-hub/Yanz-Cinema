package com.example.camera.bokeh

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import androidx.core.util.Consumer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

class BokehCameraEffect(
  targets: Int,
  executor: Executor,
  processor: SurfaceProcessor,
  errorListener: Consumer<Throwable>,
) : CameraEffect(targets, executor, processor, errorListener)

/**
 * GPU-accelerated OpenGL ES 2.0 SurfaceProcessor for real-time Portrait preview & Cinematic 1080p30 MP4 bokeh.
 * Samples a 12-tap Vogel disk bokeh kernel modulated by the ML Kit segmentation mask and rack-focus state.
 */
class BokehSurfaceProcessor(
  private val segmentationProcessor: SegmentationProcessor,
) : SurfaceProcessor {

  private val glThread = HandlerThread("XiaoYanzBokehGL").apply { start() }
  private val glHandler = Handler(glThread.looper)

  val glExecutor: Executor = Executor { runnable ->
    if (glThread.isAlive) {
      if (!glHandler.post(runnable)) {
        throw RejectedExecutionException("Bokeh GL thread shutting down")
      }
    }
  }

  private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
  private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
  private var eglConfig: EGLConfig? = null
  private var dummyPbuffer: EGLSurface = EGL14.EGL_NO_SURFACE

  private var programId = 0
  private var oesTextureId = 0
  private var maskTextureId = 0
  private var lastUploadedMaskVersion = -1L

  private var uTexMatrixLoc = -1
  private var uBlurAmountLoc = -1
  private var uFocusPointLoc = -1
  private var uFocusBgMixLoc = -1
  private var uHasSubjectLoc = -1
  private var uTexelSizeLoc = -1
  private var aPositionLoc = -1
  private var aTexCoordLoc = -1

  private var inputSurfaceTexture: SurfaceTexture? = null
  private var inputSurface: Surface? = null
  private var inputWidth = 1080
  private var inputHeight = 1920

  private val outputSurfaces = LinkedHashMap<SurfaceOutput, OutputTarget>()
  private val textureMatrix = FloatArray(16)
  private val outputMatrix = FloatArray(16)

  // Smooth rack-focus animation values
  private var animatedFocusBgMix = 0f
  private var animatedFocusX = 0.5f
  private var animatedFocusY = 0.45f
  private var lastConfigTimestamp = 0L
  private var isReleased = false

  private val quadVertices: FloatBuffer =
    ByteBuffer.allocateDirect(4 * 4 * 4)
      .order(ByteOrder.nativeOrder())
      .asFloatBuffer()
      .apply {
        // x, y, u, v
        put(
          floatArrayOf(
            -1f, -1f, 0f, 0f,
            1f, -1f, 1f, 0f,
            -1f, 1f, 0f, 1f,
            1f, 1f, 1f, 1f,
          )
        )
        position(0)
      }

  private data class OutputTarget(
    val surface: Surface,
    val eglSurface: EGLSurface,
    val width: Int,
    val height: Int,
  )

  init {
    glHandler.post { initGl() }
  }

  override fun onInputSurface(request: SurfaceRequest) {
    if (isReleased) {
      request.willNotProvideSurface()
      return
    }
    glHandler.post {
      if (isReleased) {
        request.willNotProvideSurface()
        return@post
      }
      inputSurfaceTexture?.release()
      inputSurface?.release()

      inputWidth = request.resolution.width
      inputHeight = request.resolution.height

      val st = SurfaceTexture(oesTextureId).apply {
        setDefaultBufferSize(inputWidth, inputHeight)
        setOnFrameAvailableListener({ renderFrame() }, glHandler)
      }
      val surf = Surface(st)
      inputSurfaceTexture = st
      inputSurface = surf

      request.provideSurface(surf, glExecutor) {
        surf.release()
        st.release()
        if (inputSurface === surf) inputSurface = null
        if (inputSurfaceTexture === st) inputSurfaceTexture = null
      }
    }
  }

  override fun onOutputSurface(surfaceOutput: SurfaceOutput) {
    if (isReleased) {
      surfaceOutput.close()
      return
    }
    glHandler.post {
      if (isReleased) {
        surfaceOutput.close()
        return@post
      }
      val surface = surfaceOutput.getSurface(glExecutor) {
        glHandler.post {
          outputSurfaces.remove(surfaceOutput)?.let { target ->
            if (eglDisplay != EGL14.EGL_NO_DISPLAY && target.eglSurface != EGL14.EGL_NO_SURFACE) {
              EGL14.eglDestroySurface(eglDisplay, target.eglSurface)
            }
          }
          surfaceOutput.close()
        }
      }

      val config = eglConfig ?: return@post
      val eglSurface =
        EGL14.eglCreateWindowSurface(
          eglDisplay,
          config,
          surface,
          intArrayOf(EGL14.EGL_NONE),
          0,
        )
      if (eglSurface != EGL14.EGL_NO_SURFACE) {
        outputSurfaces[surfaceOutput] =
          OutputTarget(
            surface = surface,
            eglSurface = eglSurface,
            width = surfaceOutput.size.width,
            height = surfaceOutput.size.height,
          )
      }
    }
  }

  fun release() {
    glHandler.post {
      if (isReleased) return@post
      isReleased = true

      outputSurfaces.forEach { (so, target) ->
        if (eglDisplay != EGL14.EGL_NO_DISPLAY && target.eglSurface != EGL14.EGL_NO_SURFACE) {
          EGL14.eglDestroySurface(eglDisplay, target.eglSurface)
        }
        so.close()
      }
      outputSurfaces.clear()

      inputSurface?.release()
      inputSurfaceTexture?.release()
      inputSurface = null
      inputSurfaceTexture = null

      if (programId != 0) {
        GLES20.glDeleteProgram(programId)
        programId = 0
      }
      if (oesTextureId != 0 || maskTextureId != 0) {
        GLES20.glDeleteTextures(2, intArrayOf(oesTextureId, maskTextureId), 0)
        oesTextureId = 0
        maskTextureId = 0
      }

      if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
        EGL14.eglMakeCurrent(
          eglDisplay,
          EGL14.EGL_NO_SURFACE,
          EGL14.EGL_NO_SURFACE,
          EGL14.EGL_NO_CONTEXT,
        )
        if (dummyPbuffer != EGL14.EGL_NO_SURFACE) {
          EGL14.eglDestroySurface(eglDisplay, dummyPbuffer)
        }
        if (eglContext != EGL14.EGL_NO_CONTEXT) {
          EGL14.eglDestroyContext(eglDisplay, eglContext)
        }
        EGL14.eglTerminate(eglDisplay)
      }
      eglDisplay = EGL14.EGL_NO_DISPLAY
      eglContext = EGL14.EGL_NO_CONTEXT
      dummyPbuffer = EGL14.EGL_NO_SURFACE
      glThread.quitSafely()
    }
  }

  private fun initGl() {
    eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    val version = IntArray(2)
    EGL14.eglInitialize(eglDisplay, version, 0, version, 1)

    val attribList =
      intArrayOf(
        EGL14.EGL_RED_SIZE, 8,
        EGL14.EGL_GREEN_SIZE, 8,
        EGL14.EGL_BLUE_SIZE, 8,
        EGL14.EGL_ALPHA_SIZE, 8,
        EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
        EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
        0x3142, 1, // EGL_RECORDABLE_ANDROID
        EGL14.EGL_NONE,
      )
    val configs = arrayOfNulls<EGLConfig>(1)
    val numConfigs = IntArray(1)
    EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, 1, numConfigs, 0)
    val config = configs[0] ?: run {
      Log.e(TAG, "Unable to choose EGLConfig")
      return
    }
    eglConfig = config

    eglContext =
      EGL14.eglCreateContext(
        eglDisplay,
        config,
        EGL14.EGL_NO_CONTEXT,
        intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE),
        0,
      )

    dummyPbuffer =
      EGL14.eglCreatePbufferSurface(
        eglDisplay,
        config,
        intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE),
        0,
      )
    EGL14.eglMakeCurrent(eglDisplay, dummyPbuffer, dummyPbuffer, eglContext)

    val textures = IntArray(2)
    GLES20.glGenTextures(2, textures, 0)
    oesTextureId = textures[0]
    maskTextureId = textures[1]

    GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
    GLES20.glTexParameteri(
      GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
      GLES20.GL_TEXTURE_MIN_FILTER,
      GLES20.GL_LINEAR,
    )
    GLES20.glTexParameteri(
      GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
      GLES20.GL_TEXTURE_MAG_FILTER,
      GLES20.GL_LINEAR,
    )
    GLES20.glTexParameteri(
      GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
      GLES20.GL_TEXTURE_WRAP_S,
      GLES20.GL_CLAMP_TO_EDGE,
    )
    GLES20.glTexParameteri(
      GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
      GLES20.GL_TEXTURE_WRAP_T,
      GLES20.GL_CLAMP_TO_EDGE,
    )

    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTextureId)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    // Seed 1x1 zero mask
    val seed = ByteBuffer.allocateDirect(1).put(0.toByte()).apply { position(0) }
    GLES20.glTexImage2D(
      GLES20.GL_TEXTURE_2D,
      0,
      GLES20.GL_LUMINANCE,
      1,
      1,
      0,
      GLES20.GL_LUMINANCE,
      GLES20.GL_UNSIGNED_BYTE,
      seed,
    )

    programId = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
    aPositionLoc = GLES20.glGetAttribLocation(programId, "aPosition")
    aTexCoordLoc = GLES20.glGetAttribLocation(programId, "aTexCoord")
    uTexMatrixLoc = GLES20.glGetUniformLocation(programId, "uTexMatrix")
    uBlurAmountLoc = GLES20.glGetUniformLocation(programId, "uBlurAmount")
    uFocusPointLoc = GLES20.glGetUniformLocation(programId, "uFocusPoint")
    uFocusBgMixLoc = GLES20.glGetUniformLocation(programId, "uFocusBgMix")
    uHasSubjectLoc = GLES20.glGetUniformLocation(programId, "uHasSubject")
    uTexelSizeLoc = GLES20.glGetUniformLocation(programId, "uTexelSize")
  }

  private fun renderFrame() {
    if (isReleased) return
    val st = inputSurfaceTexture ?: return
    if (eglDisplay == EGL14.EGL_NO_DISPLAY) return

    EGL14.eglMakeCurrent(eglDisplay, dummyPbuffer, dummyPbuffer, eglContext)
    st.updateTexImage()
    st.getTransformMatrix(textureMatrix)
    val timestampNs = st.timestamp

    // Upload segmentation mask only when updated
    val mask = segmentationProcessor.latestMask.get()
    if (mask != null && mask.version != lastUploadedMaskVersion) {
      lastUploadedMaskVersion = mask.version
      val buf = ByteBuffer.allocateDirect(mask.alphaData.size).put(mask.alphaData).apply { position(0) }
      GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTextureId)
      GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
      GLES20.glTexImage2D(
        GLES20.GL_TEXTURE_2D,
        0,
        GLES20.GL_LUMINANCE,
        mask.width,
        mask.height,
        0,
        GLES20.GL_LUMINANCE,
        GLES20.GL_UNSIGNED_BYTE,
        buf,
      )
    }

    val rackCfg = segmentationProcessor.rackFocusConfig.get()
    val targetBgMix = if (rackCfg.focusBackground) 1f else 0f
    // Smooth spring-like rack focus interpolation (~350ms transition)
    val now = SystemClock.uptimeMillis()
    val dt = ((now - lastConfigTimestamp).coerceIn(1L, 50L)) / 180f
    lastConfigTimestamp = now
    animatedFocusBgMix += (targetBgMix - animatedFocusBgMix) * dt.coerceAtMost(1f)
    animatedFocusX += (rackCfg.focusX - animatedFocusX) * dt.coerceAtMost(1f)
    animatedFocusY += (rackCfg.focusY - animatedFocusY) * dt.coerceAtMost(1f)

    val hasSubject = if (mask?.hasSubject == true) 1f else 0f
    val blurRadius = rackCfg.blurStrength * 0.018f

    for ((surfaceOutput, target) in outputSurfaces) {
      if (!EGL14.eglMakeCurrent(eglDisplay, target.eglSurface, target.eglSurface, eglContext)) {
        continue
      }
      surfaceOutput.updateTransformMatrix(outputMatrix, textureMatrix)

      GLES20.glViewport(0, 0, target.width, target.height)
      GLES20.glUseProgram(programId)

      GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
      GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
      GLES20.glUniform1i(GLES20.glGetUniformLocation(programId, "uCameraTex"), 0)

      GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTextureId)
      GLES20.glUniform1i(GLES20.glGetUniformLocation(programId, "uMaskTex"), 1)

      GLES20.glUniformMatrix4fv(uTexMatrixLoc, 1, false, outputMatrix, 0)
      GLES20.glUniform1f(uBlurAmountLoc, blurRadius)
      GLES20.glUniform2f(uFocusPointLoc, animatedFocusX, animatedFocusY)
      GLES20.glUniform1f(uFocusBgMixLoc, animatedFocusBgMix)
      GLES20.glUniform1f(uHasSubjectLoc, hasSubject)
      GLES20.glUniform2f(
        uTexelSizeLoc,
        1f / target.width.coerceAtLeast(1),
        1f / target.height.coerceAtLeast(1),
      )

      quadVertices.position(0)
      GLES20.glEnableVertexAttribArray(aPositionLoc)
      GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 16, quadVertices)

      quadVertices.position(2)
      GLES20.glEnableVertexAttribArray(aTexCoordLoc)
      GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 16, quadVertices)

      GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

      EGLExt.eglPresentationTimeANDROID(eglDisplay, target.eglSurface, timestampNs)
      EGL14.eglSwapBuffers(eglDisplay, target.eglSurface)
    }
  }

  private fun buildProgram(vsSource: String, fsSource: String): Int {
    val vs = compileShader(GLES20.GL_VERTEX_SHADER, vsSource)
    val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fsSource)
    val prog = GLES20.glCreateProgram()
    GLES20.glAttachShader(prog, vs)
    GLES20.glAttachShader(prog, fs)
    GLES20.glLinkProgram(prog)
    GLES20.glDeleteShader(vs)
    GLES20.glDeleteShader(fs)
    return prog
  }

  private fun compileShader(type: Int, source: String): Int {
    val shader = GLES20.glCreateShader(type)
    GLES20.glShaderSource(shader, source)
    GLES20.glCompileShader(shader)
    return shader
  }

  companion object {
    private const val TAG = "BokehSurfaceProcessor"

    private const val VERTEX_SHADER =
      """
      attribute vec4 aPosition;
      attribute vec2 aTexCoord;
      uniform mat4 uTexMatrix;
      varying vec2 vCameraUv;
      varying vec2 vScreenUv;
      void main() {
        gl_Position = aPosition;
        vec4 cam = uTexMatrix * vec4(aTexCoord, 0.0, 1.0);
        vCameraUv = cam.xy;
        vScreenUv = vec2(aTexCoord.x, 1.0 - aTexCoord.y);
      }
      """

    private const val FRAGMENT_SHADER =
      """
      #extension GL_OES_EGL_image_external : require
      precision mediump float;
      uniform samplerExternalOES uCameraTex;
      uniform sampler2D uMaskTex;
      uniform mat4 uTexMatrix;
      uniform float uBlurAmount;
      uniform vec2 uFocusPoint;
      uniform float uFocusBgMix;
      uniform float uHasSubject;
      uniform vec2 uTexelSize;
      varying vec2 vCameraUv;
      varying vec2 vScreenUv;

      void main() {
        vec4 sharp = texture2D(uCameraTex, vCameraUv);
        if (uBlurAmount <= 0.0005) {
          gl_FragColor = sharp;
          return;
        }

        float maskVal = texture2D(uMaskTex, vScreenUv).r;
        float subjectSharp = smoothstep(0.24, 0.76, maskVal);

        // If user tapped background to rack-focus, invert sharp mask smoothly
        float focusMask = mix(subjectSharp, 1.0 - subjectSharp, uFocusBgMix);

        // Fallback radial focus plane when no person/subject is segmented
        float dist = distance(vScreenUv, uFocusPoint);
        float radialSharp = 1.0 - smoothstep(0.16, 0.44, dist);

        float sharpWeight = mix(radialSharp, focusMask, uHasSubject);
        float blurFactor = (1.0 - sharpWeight);

        if (blurFactor <= 0.02) {
          gl_FragColor = sharp;
          return;
        }

        // 12-tap Vogel spiral optical bokeh kernel in texture space
        float r = uBlurAmount * blurFactor;
        vec3 acc = sharp.rgb;
        float totalW = 1.0;

        // Precomputed golden angle Vogel offsets
        vec2 offsets[12];
        offsets[0]  = vec2( 0.288,  0.000);
        offsets[1]  = vec2(-0.300,  0.275);
        offsets[2]  = vec2( 0.046, -0.498);
        offsets[3]  = vec2( 0.340,  0.463);
        offsets[4]  = vec2(-0.618, -0.171);
        offsets[5]  = vec2( 0.562, -0.435);
        offsets[6]  = vec2(-0.181,  0.742);
        offsets[7]  = vec2(-0.422, -0.703);
        offsets[8]  = vec2( 0.841,  0.146);
        offsets[9]  = vec2(-0.779,  0.453);
        offsets[10] = vec2( 0.312, -0.892);
        offsets[11] = vec2( 0.344,  0.939);

        for (int i = 0; i < 12; i++) {
          vec2 screenSample = clamp(vec2(vScreenUv.x, 1.0 - vScreenUv.y) + offsets[i] * r, 0.002, 0.998);
          vec2 camSample = (uTexMatrix * vec4(screenSample, 0.0, 1.0)).xy;
          vec3 c = texture2D(uCameraTex, camSample).rgb;
          // Subtle specular highlight boost for creamy cinema bokeh highlights
          float luma = dot(c, vec3(0.299, 0.587, 0.114));
          float w = 1.0 + smoothstep(0.75, 1.0, luma) * 0.65;
          acc += c * w;
          totalW += w;
        }

        vec3 bokehRgb = acc / totalW;
        gl_FragColor = vec4(mix(bokehRgb, sharp.rgb, sharpWeight), 1.0);
      }
      """
  }
}
