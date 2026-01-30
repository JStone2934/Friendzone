package com.jstone.friendzone

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.content.ContentValues
import android.os.Environment
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executor

class ScreenshotAccessibilityService : AccessibilityService() {
    
    companion object {
        private const val TAG = "ScreenshotService"
        
        // 静态引用，用于从其他地方调用截图
        private var instance: ScreenshotAccessibilityService? = null
        
        fun getInstance(): ScreenshotAccessibilityService? = instance
        
        fun isServiceEnabled(context: Context): Boolean {
            val enabledServices = android.provider.Settings.Secure.getString(
                context.contentResolver,
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            
            val colonSplitter = enabledServices.split(":")
            for (service in colonSplitter) {
                if (service.equals("${context.packageName}/${ScreenshotAccessibilityService::class.java.canonicalName}", ignoreCase = true)) {
                    return true
                }
            }
            return false
        }
        
        fun openAccessibilitySettings(context: Context) {
            val intent = Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
        }
    }
    
    private val handler = Handler(Looper.getMainLooper())
    private var screenshotCallback: (() -> Unit)? = null
    
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.d(TAG, "Accessibility service connected")
    }
    
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 我们不需要处理无障碍事件，只使用截图功能
    }
    
    override fun onInterrupt() {
        Log.d(TAG, "Accessibility service interrupted")
    }
    
    override fun onDestroy() {
        super.onDestroy()
        instance = null
        Log.d(TAG, "Accessibility service destroyed")
    }
    
    /**
     * 截取屏幕截图
     * @param callback 截图成功后的回调
     */
    fun takeScreenshot(callback: (() -> Unit)? = null) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Log.e(TAG, "Screenshot API requires Android 11+")
            handler.post {
                Toast.makeText(this, "截图功能需要Android 11及以上版本", Toast.LENGTH_SHORT).show()
            }
            return
        }
        
        this.screenshotCallback = callback
        
        val screenshotCallback = object : TakeScreenshotCallback {
            override fun onSuccess(screenshot: ScreenshotResult) {
                Log.d(TAG, "Screenshot taken successfully")
                val bitmap = Bitmap.wrapHardwareBuffer(
                    screenshot.hardwareBuffer,
                    screenshot.colorSpace
                )
                
                if (bitmap != null) {
                    // 转换为可变bitmap以便保存
                    val softwareBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                    saveBitmap(softwareBitmap)
                    bitmap.recycle()
                    screenshot.hardwareBuffer.close()
                } else {
                    handler.post {
                        Toast.makeText(this@ScreenshotAccessibilityService, "截图处理失败", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            
            override fun onFailure(errorCode: Int) {
                Log.e(TAG, "Screenshot failed with error code: $errorCode")
                handler.post {
                    val message = when (errorCode) {
                        ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR -> "内部错误"
                        ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> "无障碍权限不足"
                        ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "截图间隔太短"
                        ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY -> "无效显示"
                        else -> "未知错误: $errorCode"
                    }
                    Toast.makeText(this@ScreenshotAccessibilityService, "截图失败: $message", Toast.LENGTH_SHORT).show()
                }
            }
        }
        
        // 使用主线程执行器
        val executor = Executor { command -> handler.post(command) }
        
        // 调用系统截图API
        takeScreenshot(Display.DEFAULT_DISPLAY, executor, screenshotCallback)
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
                
                val uri = contentResolver.insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    contentValues
                )
                
                uri?.let {
                    contentResolver.openOutputStream(it)?.use { outputStream ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, outputStream)
                    }
                    handler.post {
                        Toast.makeText(this, "截图已保存", Toast.LENGTH_SHORT).show()
                        screenshotCallback?.invoke()
                    }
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
                
                val contentValues = ContentValues().apply {
                    put(MediaStore.Images.Media.DATA, file.absolutePath)
                }
                contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                
                handler.post {
                    Toast.makeText(this, "截图已保存", Toast.LENGTH_SHORT).show()
                    screenshotCallback?.invoke()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save screenshot", e)
            handler.post {
                Toast.makeText(this, "保存截图失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        } finally {
            bitmap.recycle()
        }
    }
}
