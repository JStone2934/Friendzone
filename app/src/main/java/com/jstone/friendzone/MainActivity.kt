package com.jstone.friendzone

import android.Manifest
import android.app.Activity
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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.media.AudioManager
import androidx.core.content.ContextCompat
import com.jstone.friendzone.ui.theme.FriendzoneTheme

class MainActivity : ComponentActivity() {

    companion object {
        private const val TAG = "MainActivity"
        const val PREFS_NAME = "friendzone_prefs"
        const val KEY_PASSION_MODE = "passion_mode"
        const val KEY_ORIGINAL_VOLUME = "original_volume"
    }

    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.entries.all { it.value }
        if (!allGranted) {
            Toast.makeText(this, "需要存储权限才能保存截图", Toast.LENGTH_LONG).show()
        }
        checkAndRequestOverlayPermission()
    }

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "需要悬浮窗权限才能显示悬浮按钮", Toast.LENGTH_LONG).show()
        }
        requestScreenCapturePermission()
    }

    private val screenCapturePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            startFloatingService(result.resultCode, result.data!!)
        } else {
            Toast.makeText(this, "需要截图权限才能使用此功能", Toast.LENGTH_LONG).show()
            startFloatingService(null, null)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        setContent {
            FriendzoneTheme {
                var passionMode by remember {
                    mutableStateOf(prefs.getBoolean(KEY_PASSION_MODE, false))
                }

                ControlPanel(
                    passionMode = passionMode,
                    onPassionModeChange = { enabled ->
                        if (!enabled) {
                            val savedVol = prefs.getInt(KEY_ORIGINAL_VOLUME, -1)
                            if (savedVol >= 0) {
                                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                                am.setStreamVolume(AudioManager.STREAM_MUSIC, savedVol, 0)
                                prefs.edit().remove(KEY_ORIGINAL_VOLUME).apply()
                            }
                        }
                        passionMode = enabled
                        prefs.edit().putBoolean(KEY_PASSION_MODE, enabled).apply()
                    }
                )
            }
        }

        Log.d(TAG, "MainActivity onCreate")

        if (intent.getBooleanExtra("requestScreenCapture", false)) {
            requestScreenCapturePermission()
            return
        }

        requestAllPermissions()
    }

    private fun requestAllPermissions() {
        val permissionsToRequest = mutableListOf<String>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES)
                != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.READ_MEDIA_IMAGES)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            overlayPermissionLauncher.launch(intent)
        } else {
            requestScreenCapturePermission()
        }
    }

    private fun requestScreenCapturePermission() {
        val mediaProjectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCapturePermissionLauncher.launch(mediaProjectionManager.createScreenCaptureIntent())
    }

    private fun startFloatingService(resultCode: Int?, data: Intent?) {
        val intent = Intent(this, FloatingWindowService::class.java).apply {
            if (resultCode != null && data != null) {
                putExtra(FloatingWindowService.EXTRA_RESULT_CODE, resultCode)
                putExtra(FloatingWindowService.EXTRA_DATA, data)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        Toast.makeText(this, "悬浮按钮已启动", Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun ControlPanel(
    passionMode: Boolean,
    onPassionModeChange: (Boolean) -> Unit
) {
    val bgColor = Color(0xFF0D0D1A)
    val cardColor = Color(0xFF1A1A2E)
    val accentColor = Color(0xFF7B61FF)
    val textPrimary = Color(0xFFF0F0F0)
    val textSecondary = Color(0xFF9090A0)

    Surface(modifier = Modifier.fillMaxSize(), color = bgColor) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp)
                .padding(top = 64.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            // 标题
            Column {
                Text(
                    text = "Friendzone",
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    color = textPrimary
                )
                Text(
                    text = "够钟了吗？",
                    fontSize = 14.sp,
                    color = textSecondary,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            HorizontalDivider(color = Color(0xFF2A2A3E), thickness = 1.dp)

            // 深情模式开关
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = cardColor)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "深情模式",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = textPrimary
                        )
                        Text(
                            text = "播放 BGM 时自动将音量调至最大",
                            fontSize = 13.sp,
                            color = textSecondary,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    Switch(
                        checked = passionMode,
                        onCheckedChange = onPassionModeChange,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = accentColor,
                            uncheckedThumbColor = textSecondary,
                            uncheckedTrackColor = Color(0xFF2A2A3E)
                        )
                    )
                }
            }

            // 功能介绍卡片
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = cardColor)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "使用说明",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = textPrimary
                    )
                    FeatureItem(
                        icon = "🔘",
                        text = "启动应用后，屏幕上会出现一个悬浮按钮",
                        textColor = textSecondary
                    )
                    FeatureItem(
                        icon = "📸",
                        text = "打开聊天界面，点击悬浮按钮即可截图分析",
                        textColor = textSecondary
                    )
                    FeatureItem(
                        icon = "🤖",
                        text = "AI 将自动判断你是否已被对方划入朋友区",
                        textColor = textSecondary
                    )
                    FeatureItem(
                        icon = "💀",
                        text = "分数越高，代表你离朋友区越近……够钟了",
                        textColor = textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun FeatureItem(icon: String, text: String, textColor: Color) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(text = icon, fontSize = 15.sp)
        Text(text = text, fontSize = 14.sp, color = textColor, lineHeight = 20.sp)
    }
}
