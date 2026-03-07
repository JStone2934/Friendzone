package com.jstone.friendzone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.animation.DecelerateInterpolator
import androidx.core.app.NotificationCompat
import com.bumptech.glide.Glide
import kotlin.math.cos
import kotlin.math.sin

class FloatingWindowService : Service() {
    private var windowManager: WindowManager? = null
    private var floatingView: View? = null
    private var params: WindowManager.LayoutParams? = null
    private var screenshotHelper: ScreenshotHelper? = null
    private var toastView: View? = null  // 改为View类型，可以是TextView或ImageView
    private var toastParams: WindowManager.LayoutParams? = null
    private var mediaPlayer: MediaPlayer? = null
    private var audioManager: AudioManager? = null
    private var visionApiClient: VisionApiClient? = null
    private val handler = Handler(Looper.getMainLooper())

    // 加载动画相关
    private var isLoading = false
    private var loadingAngle = 0.0
    private var originalX = 0
    private var originalY = 0
    private var loadingTextView: TextView? = null
    private var loadingDotCount = 0
    private val loadingTextRunnable = object : Runnable {
        override fun run() {
            if (!isLoading) return
            loadingDotCount = (loadingDotCount % 6) + 1
            loadingTextView?.text = "分析中" + ".".repeat(loadingDotCount)
            handler.postDelayed(this, 300)
        }
    }
    private val loadingRunnable = object : Runnable {
        override fun run() {
            if (!isLoading) return
            val metrics = resources.displayMetrics
            val btnSize = (84 * metrics.density).toInt()  // 60dp button + 12dp padding * 2
            val radius = (90 * metrics.density).toInt()
            params?.x = metrics.widthPixels / 2 - btnSize / 2 + (radius * cos(loadingAngle)).toInt()
            params?.y = metrics.heightPixels / 2 - btnSize / 2 + (radius * sin(loadingAngle)).toInt()
            try { windowManager?.updateViewLayout(floatingView, params) } catch (e: Exception) { }
            loadingAngle += 0.07
            handler.postDelayed(this, 16)
        }
    }

    companion object {
        private const val TAG = "FloatingWindowService"
        private const val NOTIFICATION_ID = 1
        private const val CHANNEL_ID = "FloatingWindowChannel"
        const val ACTION_UPDATE_SCREEN_CAPTURE = "com.jstone.friendzone.UPDATE_SCREEN_CAPTURE"
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_DATA = "data"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "onCreate called")
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, createNotification())
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        visionApiClient = VisionApiClient(BuildConfig.ARK_API_KEY)
    }
    
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "===== onStartCommand called =====")
        Log.d(TAG, "intent is null: ${intent == null}")
        Log.d(TAG, "action: ${intent?.action}")
        Log.d(TAG, "intent extras: ${intent?.extras?.keySet()?.joinToString()}")
        
        // 如果悬浮窗还未显示，则显示它
        if (floatingView == null) {
            Log.d(TAG, "Showing floating window")
            showFloatingWindow()
        } else {
            Log.d(TAG, "Floating window already shown")
        }
        
        // 处理截屏权限数据
        intent?.let {
            val resultCode = it.getIntExtra(EXTRA_RESULT_CODE, Int.MIN_VALUE)
            Log.d(TAG, "resultCode from intent: $resultCode")
            
            val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                it.getParcelableExtra(EXTRA_DATA, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                it.getParcelableExtra<Intent>(EXTRA_DATA)
            }
            
            Log.d(TAG, "data is null: ${data == null}")
            
            // RESULT_OK 在 Android 中的值就是 -1，所以只检查 data 是否为空
            if (data != null && resultCode != Int.MIN_VALUE) {
                Log.d(TAG, "Initializing screenshot helper with media projection")
                // 重新创建 screenshotHelper 并设置权限
                screenshotHelper?.release()
                screenshotHelper = ScreenshotHelper(this) { bitmap -> onBitmapReady(bitmap) }
                screenshotHelper?.setMediaProjection(resultCode, data)
            } else {
                Log.w(TAG, "No valid screen capture data received, resultCode=$resultCode, data=$data")
                // 如果没有截屏权限，依然创建 helper（但不能截屏）
                if (screenshotHelper == null) {
                    screenshotHelper = ScreenshotHelper(this) { bitmap -> onBitmapReady(bitmap) }
                }
            }
        } ?: run {
            Log.w(TAG, "Intent is null in onStartCommand")
            // 如果 Intent 为空且 helper 未初始化，则创建它
            if (screenshotHelper == null) {
                screenshotHelper = ScreenshotHelper(this) { bitmap -> onBitmapReady(bitmap) }
            }
        }
        
        return START_STICKY
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "悬浮窗服务",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "保持悬浮按钮显示"
            }
            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        val notificationIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, notificationIntent,
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Friendzone")
            .setContentText("悬浮按钮正在运行")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(pendingIntent)
            .build()
    }

    private fun showFloatingWindow() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 100
            y = 100
        }

        floatingView = LayoutInflater.from(this).inflate(R.layout.floating_button, null)

        setupTouchListener()
        windowManager?.addView(floatingView, params)
    }

    private fun setupTouchListener() {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        floatingView?.setOnTouchListener { view, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params?.x ?: 0
                    initialY = params?.y ?: 0
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    // 按下：内层圆形缩小到 80%
                    val btn = floatingView?.findViewById<View>(R.id.floating_button)
                    btn?.animate()?.scaleX(0.8f)?.scaleY(0.8f)?.setDuration(80)?.start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params?.x = initialX + (event.rawX - initialTouchX).toInt()
                    params?.y = initialY + (event.rawY - initialTouchY).toInt()
                    windowManager?.updateViewLayout(floatingView, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    // 抬起：先超弹到 115%，再回到原始大小
                    val btn = floatingView?.findViewById<View>(R.id.floating_button)
                    btn?.animate()?.scaleX(1.15f)?.scaleY(1.15f)?.setDuration(100)
                        ?.withEndAction {
                            btn.animate().scaleX(1f).scaleY(1f).setDuration(80).start()
                        }?.start()
                    val deltaX = event.rawX - initialTouchX
                    val deltaY = event.rawY - initialTouchY
                    if (deltaX * deltaX + deltaY * deltaY < 25) {
                        screenshotHelper?.takeScreenshot()
                    }
                    true
                }
                else -> false
            }
        }
    }
    
    override fun onDestroy() {
        super.onDestroy()
        screenshotHelper?.release()
        floatingView?.let {
            windowManager?.removeView(it)
        }
        removeToastView()
    }
    
    private fun startLoadingAnimation() {
        isLoading = true
        originalX = params?.x ?: 0
        originalY = params?.y ?: 0

        val metrics = resources.displayMetrics
        val btnSize = (84 * metrics.density).toInt()
        val radius = (90 * metrics.density).toInt()
        val startX = originalX
        val startY = originalY
        // 入场目标：圆周起点 (angle=0)
        val targetX = metrics.widthPixels / 2 - btnSize / 2 + radius
        val targetY = metrics.heightPixels / 2 - btnSize / 2

        // 显示"分析中"文字（位于屏幕中心偏下）
        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

        val textOffsetY = (metrics.heightPixels * 0.15).toInt()
        loadingTextView = TextView(this).apply {
            text = "分析中."
            textSize = 22f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            setShadowLayer(8f, 3f, 3f, Color.BLACK)
            setBackgroundColor(Color.TRANSPARENT)
            gravity = Gravity.CENTER
        }
        val textParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            y = textOffsetY
        }
        windowManager?.addView(loadingTextView, textParams)
        loadingDotCount = 0
        handler.post(loadingTextRunnable)

        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 400
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                params?.x = (startX + (targetX - startX) * t).toInt()
                params?.y = (startY + (targetY - startY) * t).toInt()
                try { windowManager?.updateViewLayout(floatingView, params) } catch (e: Exception) { }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (isLoading) {
                        loadingAngle = 0.0
                        handler.post(loadingRunnable)
                    }
                }
            })
        }.start()
    }

    private fun stopLoadingAnimation() {
        if (!isLoading) return
        isLoading = false
        handler.removeCallbacks(loadingRunnable)
        handler.removeCallbacks(loadingTextRunnable)
        loadingTextView?.let {
            try { windowManager?.removeView(it) } catch (e: Exception) { }
        }
        loadingTextView = null

        val currentX = params?.x ?: originalX
        val currentY = params?.y ?: originalY
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 300
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                params?.x = (currentX + (originalX - currentX) * t).toInt()
                params?.y = (currentY + (originalY - currentY) * t).toInt()
                try { windowManager?.updateViewLayout(floatingView, params) } catch (e: Exception) { }
            }
        }.start()
    }

    private fun onBitmapReady(bitmap: Bitmap) {
        removeToastView()
        startLoadingAnimation()

        visionApiClient?.analyze(bitmap) { score ->
            handler.post {
                stopLoadingAnimation()
                val trimmed = score?.trim()
                val numericScore = trimmed?.toIntOrNull()
                when {
                    trimmed == null || trimmed.equals("NA", ignoreCase = true) -> showNaResult()
                    trimmed.equals("NC", ignoreCase = true) -> showBreakupResult()
                    numericScore != null && numericScore < 30 -> showFlowerResult()
                    else -> showTimesUpText()
                }
            }
        }
    }

    private fun showFlowerResult() {
        removeToastViewOnly()

        val imageView = ImageView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        toastView = imageView

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val displayMetrics = resources.displayMetrics
        val imgSize = (displayMetrics.widthPixels * 0.8).toInt()

        toastParams = WindowManager.LayoutParams(
            imgSize, imgSize, layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.CENTER }

        applyPassionBrightness()
        imageView.alpha = 0f
        windowManager?.addView(toastView, toastParams)
        imageView.animate().alpha(1f).setDuration(1500).start()

        Glide.with(this).load(R.raw.flower).into(imageView)

        playFlowerSound()

        // 5秒后开始淡出（1秒动画），6秒时移除并恢复亮度
        handler.postDelayed({
            imageView.animate().alpha(0f).setDuration(1000).withEndAction {
                removeToastViewOnly()
                restorePassionBrightness()
            }.start()
        }, 5000)
    }

    private fun showBreakupResult() {
        removeToastViewOnly()

        val imageView = ImageView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        toastView = imageView

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val displayMetrics = resources.displayMetrics
        val imgSize = (displayMetrics.widthPixels * 0.8).toInt()

        toastParams = WindowManager.LayoutParams(
            imgSize, imgSize, layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.CENTER }

        applyPassionBrightness()
        imageView.alpha = 0f
        windowManager?.addView(toastView, toastParams)
        imageView.animate().alpha(1f).setDuration(1500).start()

        Glide.with(this).load(R.raw.drink).into(imageView)

        playBreakupSound()

        handler.postDelayed({
            imageView.animate().alpha(0f).setDuration(1000).withEndAction {
                removeToastViewOnly()
                restorePassionBrightness()
            }.start()
        }, 5000)
    }

    private fun playBreakupSound() {
        try {
            mediaPlayer?.release()
            mediaPlayer = null
            applyPassionVolume()
            mediaPlayer = MediaPlayer.create(this, R.raw.breakup_cut).apply {
                setOnCompletionListener { mp ->
                    mp.release()
                    mediaPlayer = null
                }
                start()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to play breakup sound", e)
        }
    }

    private fun playFlowerSound() {
        try {
            mediaPlayer?.release()
            mediaPlayer = null
            applyPassionVolume()
            mediaPlayer = MediaPlayer.create(this, R.raw.showflower).apply {
                setOnCompletionListener { mp ->
                    mp.release()
                    mediaPlayer = null
                }
                start()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to play flower sound", e)
        }
    }


    fun showScreenshotSuccess() {
        handler.post {
            try {
                // 如果已经有提示在显示，先移除
                removeToastView()
                
                // 第一阶段：显示蓝色"分析中。。。"3秒
                showAnalyzingText()
                
                // 3秒后进入第二阶段
                handler.postDelayed({
                    showTimesUpText()
                }, 3000)
                
            } catch (e: Exception) {
                Log.e(TAG, "Failed to show toast view", e)
            }
        }
    }
    
    private fun showAnalyzingText() {
        // 创建蓝色"分析中。。。"文本
        toastView = TextView(this).apply {
            text = "分\n析\n中\n。\n。\n。"  // 竖版排列
            textSize = 80f
            setTextColor(Color.parseColor("#0066FF"))  // 蓝色
            typeface = Typeface.DEFAULT_BOLD
            setBackgroundColor(Color.TRANSPARENT)
            gravity = Gravity.CENTER
            setLineSpacing(0f, 0.7f)  // 调整行间距
            // 立体阴影效果
            setShadowLayer(10f, 5f, 5f, Color.parseColor("#003388"))  // 深蓝色阴影
        }
        
        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }
        
        toastParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }
        
        windowManager?.addView(toastView, toastParams)
    }
    
    private fun showNaResult() {
        showGifResult(R.raw.na)

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

        val gifSize = (resources.displayMetrics.widthPixels * 0.8).toInt()
        val marginPx = (16 * resources.displayMetrics.density).toInt()

        val captionView = TextView(this).apply {
            text = "聊天在哪呢.....？"
            textSize = 36f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            setShadowLayer(8f, 3f, 3f, Color.BLACK)
            setBackgroundColor(Color.TRANSPARENT)
            gravity = Gravity.CENTER
        }

        val captionParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            y = gifSize / 2 + marginPx
        }

        windowManager?.addView(captionView, captionParams)
        handler.postDelayed({
            try { windowManager?.removeView(captionView) } catch (e: Exception) { }
        }, 6000)
    }

    private fun showTimesUpText() {
        showGifResult(R.raw.n10)
        playTimesUpSound()
    }

    private fun showGifResult(gifRes: Int) {
        removeToastViewOnly()

        val imageView = ImageView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        toastView = imageView

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

        val gifSize = (resources.displayMetrics.widthPixels * 0.8).toInt()

        toastParams = WindowManager.LayoutParams(
            gifSize, gifSize, layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.CENTER }

        applyPassionBrightness()
        windowManager?.addView(toastView, toastParams)

        Glide.with(this).asGif().load(gifRes).into(imageView)

        handler.postDelayed({
            removeToastViewOnly()
            restorePassionBrightness()
        }, 6000)
    }

    private fun isPassionMode(): Boolean =
        getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(MainActivity.KEY_PASSION_MODE, false)

    private fun applyPassionVolume() {
        val prefs = getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(MainActivity.KEY_PASSION_MODE, false) &&
            prefs.getBoolean(MainActivity.KEY_VOLUME_MAX, false)) {
            val am = audioManager ?: return
            val current = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
            val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
            prefs.edit().putInt(MainActivity.KEY_ORIGINAL_VOLUME, current).apply()
            am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, max, 0)
        }
    }

    private fun applyPassionBrightness() {
        val prefs = getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(MainActivity.KEY_PASSION_MODE, false) &&
            prefs.getBoolean(MainActivity.KEY_BRIGHTNESS_MAX, false)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !android.provider.Settings.System.canWrite(this)) return
            val current = android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, 128)
            prefs.edit().putInt(MainActivity.KEY_ORIGINAL_BRIGHTNESS, current).apply()
            android.provider.Settings.System.putInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, 255)
        }
    }

    private fun restorePassionBrightness() {
        val prefs = getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getInt(MainActivity.KEY_ORIGINAL_BRIGHTNESS, -1)
        if (saved >= 0) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || android.provider.Settings.System.canWrite(this)) {
                android.provider.Settings.System.putInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, saved)
            }
            prefs.edit().remove(MainActivity.KEY_ORIGINAL_BRIGHTNESS).apply()
        }
    }

    private fun playTimesUpSound() {
        try {
            mediaPlayer?.release()
            mediaPlayer = null
            applyPassionVolume()
            mediaPlayer = MediaPlayer.create(this, R.raw.timesup_cut).apply {
                setOnCompletionListener { mp ->
                    mp.release()
                    mediaPlayer = null
                }
                start()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to play sound", e)
        }
    }
    
    // 只移除文字，不停止音乐
    private fun removeToastViewOnly() {
        toastView?.let {
            try {
                windowManager?.removeView(it)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to remove toast view", e)
            }
        }
        toastView = null
    }
    
    private fun removeToastView() {
        stopLoadingAnimation()
        removeToastViewOnly()

        // 停止音乐并恢复音量
        mediaPlayer?.let { mp ->
            try {
                if (mp.isPlaying) {
                    mp.stop()
                }
            } catch (e: Exception) {
                Log.w(TAG, "MediaPlayer state error", e)
            }
            try {
                mp.release()
            } catch (e: Exception) {
                Log.w(TAG, "MediaPlayer release error", e)
            }
        }
        mediaPlayer = null
    }
}
