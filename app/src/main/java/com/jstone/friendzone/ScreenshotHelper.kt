package com.jstone.friendzone

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer

class ScreenshotHelper(private val context: Context, private val onScreenshotSuccess: (() -> Unit)? = null) {
    private var mediaProjection: MediaProjection? = null
    private var imageReader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private val handler = Handler(Looper.getMainLooper())
    
    companion object {
        private const val TAG = "ScreenshotHelper"
    }
    
    // MediaProjection回调，Android 14+需要
    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            Log.d(TAG, "MediaProjection stopped")
            cleanup()
        }
    }
    
    fun setMediaProjection(resultCode: Int, data: Intent) {
        Log.d(TAG, "setMediaProjection called with resultCode: $resultCode")
        val projectionManager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjection = projectionManager.getMediaProjection(resultCode, data)
        
        // Android 14+ 需要注册callback
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            mediaProjection?.registerCallback(projectionCallback, handler)
        }
        
        Log.d(TAG, "mediaProjection set: ${mediaProjection != null}")
    }
    
    fun takeScreenshot() {
        Log.d(TAG, "takeScreenshot called, mediaProjection is null: ${mediaProjection == null}")
        if (mediaProjection == null) {
            Log.w(TAG, "Media projection is null, requesting permission again")
            // 静默请求权限，不显示Toast
            try {
                // 打开MainActivity重新申请权限
                val intent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra("requestScreenCapture", true)
                }
                context.startActivity(intent)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start activity for permission request", e)
                Toast.makeText(context, "无法打开权限申请页面: ${e.message}", Toast.LENGTH_SHORT).show()
            }
            return
        }
        
        try {
            captureScreen()
        } catch (e: Exception) {
            Log.e(TAG, "Screenshot failed", e)
            Toast.makeText(context, "截屏失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
    
    private fun captureScreen() {
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        
        val width: Int
        val height: Int
        val density: Int
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val windowMetrics = windowManager.currentWindowMetrics
            val bounds = windowMetrics.bounds
            width = bounds.width()
            height = bounds.height()
            density = context.resources.configuration.densityDpi
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            width = metrics.widthPixels
            height = metrics.heightPixels
            density = metrics.densityDpi
        }
        
        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "ScreenCapture",
            width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, null
        )
        
        Handler(Looper.getMainLooper()).postDelayed({
            val image = imageReader?.acquireLatestImage()
            if (image != null) {
                val bitmap = imageToBitmap(image)
                image.close()
                saveBitmap(bitmap)
                cleanup()
            } else {
                Toast.makeText(context, "截图失败", Toast.LENGTH_SHORT).show()
                cleanup()
            }
        }, 100)
    }
    
    private fun imageToBitmap(image: Image): Bitmap {
        val planes = image.planes
        val buffer: ByteBuffer = planes[0].buffer
        val pixelStride = planes[0].pixelStride
        val rowStride = planes[0].rowStride
        val rowPadding = rowStride - pixelStride * image.width
        
        val bitmap = Bitmap.createBitmap(
            image.width + rowPadding / pixelStride,
            image.height,
            Bitmap.Config.ARGB_8888
        )
        bitmap.copyPixelsFromBuffer(buffer)
        
        return if (rowPadding == 0) {
            bitmap
        } else {
            Bitmap.createBitmap(bitmap, 0, 0, image.width, image.height)
        }
    }
    
    private fun saveBitmap(bitmap: Bitmap) {
        try {
            val timestamp = System.currentTimeMillis()
            val filename = "Screenshot_$timestamp.png"
            
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val contentValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
                    put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Screenshots")
                }
                
                val uri: Uri? = context.contentResolver.insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    contentValues
                )
                
                uri?.let {
                    context.contentResolver.openOutputStream(it)?.use { outputStream ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, outputStream)
                    }
                    Toast.makeText(context, "截图已保存", Toast.LENGTH_SHORT).show()
                    onScreenshotSuccess?.invoke()
                }
            } else {
                val picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                val screenshotsDir = File(picturesDir, "Screenshots")
                if (!screenshotsDir.exists()) {
                    screenshotsDir.mkdirs()
                }
                
                val file = File(screenshotsDir, filename)
                FileOutputStream(file).use { outputStream ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, outputStream)
                }
                
                // 通知媒体库更新
                val contentValues = ContentValues().apply {
                    put(MediaStore.Images.Media.DATA, file.absolutePath)
                }
                context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                
                Toast.makeText(context, "截图已保存", Toast.LENGTH_SHORT).show()
                onScreenshotSuccess?.invoke()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(context, "保存截图失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
    
    private fun cleanup() {
        virtualDisplay?.release()
        imageReader?.close()
        virtualDisplay = null
        imageReader = null
        
        // MediaProjection只能使用一次，使用后必须释放并重新请求
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            mediaProjection?.unregisterCallback(projectionCallback)
        }
        mediaProjection?.stop()
        mediaProjection = null
    }
    
    fun release() {
        cleanup()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            mediaProjection?.unregisterCallback(projectionCallback)
        }
        mediaProjection?.stop()
        mediaProjection = null
    }
}
