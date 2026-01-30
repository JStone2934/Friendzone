package com.jstone.friendzone

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.content.ContextCompat
import com.jstone.friendzone.ui.theme.FriendzoneTheme

class MainActivity : ComponentActivity() {
    
    companion object {
        private const val TAG = "MainActivity"
        private const val PREFS_NAME = "friendzone_prefs"
        private const val KEY_SCREEN_CAPTURE_GRANTED = "screen_capture_granted"
        
        fun isScreenCaptureGranted(context: Context): Boolean {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_SCREEN_CAPTURE_GRANTED, false)
        }
        
        fun getScreenCaptureData(context: Context): Pair<Int, Intent>? {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val granted = prefs.getBoolean(KEY_SCREEN_CAPTURE_GRANTED, false)
            if (!granted) return null
            
            val resultCode = prefs.getInt("resultCode", -1)
            val intentData = prefs.getString("intentData", null)
            if (resultCode == -1 || intentData == null) return null
            
            // 注意：实际上Intent无法完美序列化到SharedPreferences
            // 这里只是标记权限已授予，真实的Intent需要在Service中重新获取
            return null
        }
    }
    
    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.entries.all { it.value }
        if (allGranted) {
            checkAndRequestOverlayPermission()
        } else {
            Toast.makeText(this, "需要存储权限才能保存截图", Toast.LENGTH_LONG).show()
            checkAndRequestOverlayPermission()
        }
    }
    
    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (Settings.canDrawOverlays(this)) {
                requestScreenCapturePermission()
            } else {
                Toast.makeText(this, "需要悬浮窗权限才能显示悬浮按钮", Toast.LENGTH_LONG).show()
                requestScreenCapturePermission()
            }
        }
    }
    
    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        Log.d(TAG, "Screen capture result: resultCode=${result.resultCode}, data=${result.data}, RESULT_OK=$RESULT_OK")
        if (result.resultCode == RESULT_OK && result.data != null) {
            // 保存截屏权限状态
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_SCREEN_CAPTURE_GRANTED, true)
                .apply()
            
            Log.d(TAG, "Starting service with screen capture permission")
            // 启动或更新Service
            val intent = Intent(this, FloatingWindowService::class.java).apply {
                action = FloatingWindowService.ACTION_UPDATE_SCREEN_CAPTURE
                putExtra(FloatingWindowService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(FloatingWindowService.EXTRA_DATA, result.data)
            }
            Log.d(TAG, "Intent extras: resultCode=${result.resultCode}, data=$result.data")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
            Toast.makeText(this, "悬浮按钮已启动，点击可截屏", Toast.LENGTH_LONG).show()
            finish() // 关闭Activity，返回桌面
        } else {
            Log.w(TAG, "Screen capture permission denied or cancelled")
            Toast.makeText(this, "截屏权限被拒绝，悬浮按钮将无法截屏。\n点击按钮可重新申请权限。", Toast.LENGTH_LONG).show()
            // 即使没有截屏权限也启动悬浮窗，但截屏功能将不可用
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_SCREEN_CAPTURE_GRANTED, false)
                .apply()
            startFloatingServiceWithoutCapture()
            finish() // 关闭Activity
        }
    }
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FriendzoneTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    Greeting(
                        name = "Android",
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }
        
        Log.d(TAG, "MainActivity onCreate")
        
        // 检查是否需要重新申请截屏权限
        val requestScreenCapture = intent?.getBooleanExtra("requestScreenCapture", false) ?: false
        if (requestScreenCapture) {
            Log.d(TAG, "Requesting screen capture permission again")
            // 检查悬浮窗权限
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                if (Settings.canDrawOverlays(this)) {
                    requestScreenCapturePermission()
                } else {
                    Toast.makeText(this, "需要先授予悬浮窗权限", Toast.LENGTH_SHORT).show()
                    requestAllPermissions()
                }
            } else {
                requestScreenCapturePermission()
            }
        } else {
            requestAllPermissions()
        }
    }
    
    private fun requestAllPermissions() {
        // 首先请求存储权限
        val permissionsToRequest = mutableListOf<String>()
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Android 13+ 使用 READ_MEDIA_IMAGES
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) 
                != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.READ_MEDIA_IMAGES)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) 
                != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            // Android 12 及以下使用 READ_EXTERNAL_STORAGE
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) 
                != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }
        
        if (permissionsToRequest.isNotEmpty()) {
            storagePermissionLauncher.launch(permissionsToRequest.toTypedArray())
        } else {
            checkAndRequestOverlayPermission()
        }
    }
    
    private fun checkAndRequestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                overlayPermissionLauncher.launch(intent)
            } else {
                requestScreenCapturePermission()
            }
        } else {
            requestScreenCapturePermission()
        }
    }
    
    private fun requestScreenCapturePermission() {
        val projectionManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
    }
    
    private fun startFloatingServiceWithoutCapture() {
        val intent = Intent(this, FloatingWindowService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }
}

@Composable
fun Greeting(name: String, modifier: Modifier = Modifier) {
    Text(
        text = "Hello $name!",
        modifier = modifier
    )
}

@Preview(showBackground = true)
@Composable
fun GreetingPreview() {
    FriendzoneTheme {
        Greeting("Android")
    }
}