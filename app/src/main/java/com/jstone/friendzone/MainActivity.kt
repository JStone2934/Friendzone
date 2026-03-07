package com.jstone.friendzone

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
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
import androidx.core.content.ContextCompat
import com.jstone.friendzone.ui.theme.FriendzoneTheme

class MainActivity : ComponentActivity() {

    companion object {
        private const val TAG = "MainActivity"
        const val PREFS_NAME = "friendzone_prefs"
        const val KEY_PASSION_MODE = "passion_mode"
        const val KEY_VOLUME_MAX = "volume_max"
        const val KEY_BRIGHTNESS_MAX = "brightness_max"
        const val KEY_ORIGINAL_VOLUME = "original_volume"
        const val KEY_ORIGINAL_BRIGHTNESS = "original_brightness"
    }

    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (!permissions.entries.all { it.value }) {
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
                var passionMode by remember { mutableStateOf(prefs.getBoolean(KEY_PASSION_MODE, false)) }
                var volumeMax  by remember { mutableStateOf(prefs.getBoolean(KEY_VOLUME_MAX, false)) }
                var brightnessMax by remember { mutableStateOf(prefs.getBoolean(KEY_BRIGHTNESS_MAX, false)) }

                ControlPanel(
                    passionMode = passionMode,
                    volumeMax = volumeMax,
                    brightnessMax = brightnessMax,
                    onPassionModeChange = { enabled ->
                        if (!enabled) {
                            // 关闭主开关时，同时关闭所有子功能并恢复
                            if (volumeMax) {
                                restoreVolume(prefs)
                                volumeMax = false
                                prefs.edit().putBoolean(KEY_VOLUME_MAX, false).apply()
                            }
                            if (brightnessMax) {
                                brightnessMax = false
                                prefs.edit().putBoolean(KEY_BRIGHTNESS_MAX, false).apply()
                            }
                        }
                        passionMode = enabled
                        prefs.edit().putBoolean(KEY_PASSION_MODE, enabled).apply()
                    },
                    onVolumMaxChange = { enabled ->
                        if (enabled) {
                            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                            val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            prefs.edit().putInt(KEY_ORIGINAL_VOLUME, current).apply()
                            am.setStreamVolume(AudioManager.STREAM_MUSIC, max, 0)
                        } else {
                            restoreVolume(prefs)
                        }
                        volumeMax = enabled
                        prefs.edit().putBoolean(KEY_VOLUME_MAX, enabled).apply()
                    },
                    onBrightnessMaxChange = { enabled ->
                        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.System.canWrite(this)) {
                            Toast.makeText(this, "请授予「修改系统设置」权限", Toast.LENGTH_LONG).show()
                            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
                        } else {
                            brightnessMax = enabled
                            prefs.edit().putBoolean(KEY_BRIGHTNESS_MAX, enabled).apply()
                        }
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

    private fun restoreVolume(prefs: android.content.SharedPreferences) {
        val saved = prefs.getInt(KEY_ORIGINAL_VOLUME, -1)
        if (saved >= 0) {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.setStreamVolume(AudioManager.STREAM_MUSIC, saved, 0)
            prefs.edit().remove(KEY_ORIGINAL_VOLUME).apply()
        }
    }


    private fun requestAllPermissions() {
        val permissionsToRequest = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED)
                permissionsToRequest.add(Manifest.permission.READ_MEDIA_IMAGES)
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED)
                permissionsToRequest.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        if (permissionsToRequest.isNotEmpty()) storagePermissionLauncher.launch(permissionsToRequest.toTypedArray())
        else checkAndRequestOverlayPermission()
    }

    private fun checkAndRequestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            overlayPermissionLauncher.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } else {
            requestScreenCapturePermission()
        }
    }

    private fun requestScreenCapturePermission() {
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCapturePermissionLauncher.launch(mgr.createScreenCaptureIntent())
    }

    private fun startFloatingService(resultCode: Int?, data: Intent?) {
        val intent = Intent(this, FloatingWindowService::class.java).apply {
            if (resultCode != null && data != null) {
                putExtra(FloatingWindowService.EXTRA_RESULT_CODE, resultCode)
                putExtra(FloatingWindowService.EXTRA_DATA, data)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
        Toast.makeText(this, "悬浮按钮已启动", Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun ControlPanel(
    passionMode: Boolean,
    volumeMax: Boolean,
    brightnessMax: Boolean,
    onPassionModeChange: (Boolean) -> Unit,
    onVolumMaxChange: (Boolean) -> Unit,
    onBrightnessMaxChange: (Boolean) -> Unit
) {
    val bgColor      = Color(0xFF0D0D1A)
    val cardColor    = Color(0xFF1A1A2E)
    val accentColor  = Color(0xFF7B61FF)
    val subAccent    = Color(0xFF4ECDC4)
    val textPrimary  = Color(0xFFF0F0F0)
    val textSecondary = Color(0xFF9090A0)
    val dividerColor = Color(0xFF2A2A3E)

    Surface(modifier = Modifier.fillMaxSize(), color = bgColor) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp)
                .padding(top = 64.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Column {
                Text("Friendzone", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = textPrimary)
                Text("够钟了吗？", fontSize = 14.sp, color = textSecondary, modifier = Modifier.padding(top = 4.dp))
            }

            HorizontalDivider(color = dividerColor, thickness = 1.dp)

            // 深情模式卡片（含子开关）
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = cardColor)) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // 主开关
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("深情模式", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = textPrimary)
                            Text("开启后可激活以下沉浸选项", fontSize = 13.sp, color = textSecondary, modifier = Modifier.padding(top = 4.dp))
                        }
                        Switch(
                            checked = passionMode,
                            onCheckedChange = onPassionModeChange,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White, checkedTrackColor = accentColor,
                                uncheckedThumbColor = textSecondary, uncheckedTrackColor = dividerColor
                            )
                        )
                    }

                    // 子开关（仅深情模式开启时显示）
                    AnimatedVisibility(visible = passionMode, enter = expandVertically(), exit = shrinkVertically()) {
                        Column {
                            HorizontalDivider(color = dividerColor, thickness = 1.dp, modifier = Modifier.padding(horizontal = 16.dp))
                            SubToggleRow(
                                label = "声音调到最大",
                                description = "播放 BGM 时自动设为最大音量",
                                checked = volumeMax,
                                onCheckedChange = onVolumMaxChange,
                                accentColor = subAccent,
                                textPrimary = textPrimary,
                                textSecondary = textSecondary,
                                dividerColor = dividerColor
                            )
                            HorizontalDivider(color = dividerColor, thickness = 1.dp, modifier = Modifier.padding(horizontal = 16.dp))
                            SubToggleRow(
                                label = "屏幕亮度调到最高",
                                description = "展示分析结果时自动调至最高亮度",
                                checked = brightnessMax,
                                onCheckedChange = onBrightnessMaxChange,
                                accentColor = subAccent,
                                textPrimary = textPrimary,
                                textSecondary = textSecondary,
                                dividerColor = dividerColor
                            )
                        }
                    }
                }
            }

            // 功能说明卡片
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = cardColor)) {
                Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("使用说明", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = textPrimary)
                    FeatureItem("🔘", "启动应用后，屏幕上会出现一个悬浮按钮", textSecondary)
                    FeatureItem("📸", "打开聊天界面，点击悬浮按钮即可截图分析", textSecondary)
                    FeatureItem("🤖", "AI 将自动判断你是否已被对方划入朋友区", textSecondary)
                    FeatureItem("💀", "分数越高，代表你离朋友区越近……够钟了", textSecondary)
                }
            }
        }
    }
}

@Composable
private fun SubToggleRow(
    label: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    accentColor: Color,
    textPrimary: Color,
    textSecondary: Color,
    dividerColor: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = textPrimary)
            Text(description, fontSize = 12.sp, color = textSecondary, modifier = Modifier.padding(top = 3.dp))
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White, checkedTrackColor = accentColor,
                uncheckedThumbColor = textSecondary, uncheckedTrackColor = dividerColor
            )
        )
    }
}

@Composable
private fun FeatureItem(icon: String, text: String, textColor: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Text(icon, fontSize = 15.sp)
        Text(text, fontSize = 14.sp, color = textColor, lineHeight = 20.sp)
    }
}
