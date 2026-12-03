package com.hiarcher.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.util.Locale
import kotlin.math.roundToInt

private val BgDark = Color(0xFF0F172A)
private val CardDark = Color(0xFF1E293B)
private val AccentCyan = Color(0xFF38BDF8)
private val AccentGreen = Color(0xFF22C55E)
private val AccentAmber = Color(0xFFF59E0B)
private val AccentRed = Color(0xFFEF4444)
private val TextMuted = Color(0xFF94A3B8)

private val HiArcherDarkScheme = darkColorScheme(
    primary = AccentCyan,
    secondary = AccentGreen,
    background = BgDark,
    surface = CardDark,
    onBackground = Color.White,
    onSurface = Color.White
)

class MainActivity : ComponentActivity() {
    private lateinit var bleManager: BleManager
    private lateinit var storage: SessionStorage

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        bleManager = BleManager(applicationContext)
        storage = SessionStorage(applicationContext)

        setContent {
            MaterialTheme(colorScheme = HiArcherDarkScheme) {
                Surface(modifier = Modifier.fillMaxSize(), color = BgDark) {
                    HiArcherApp(bleManager = bleManager, storage = storage)
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        bleManager.release()
    }
}

@Composable
fun HiArcherApp(bleManager: BleManager, storage: SessionStorage) {
    val context = LocalContext.current
    val bleUiState by bleManager.uiState.collectAsState()
    var selectedTab by remember { mutableIntStateOf(0) }
    var sessions by remember { mutableStateOf(storage.getSessions()) }

    val requiredPermissions = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.all { it }) {
            bleManager.startScanAndConnect()
        } else {
            Toast.makeText(context, "需要蓝牙权限才能连接 HiArcher", Toast.LENGTH_SHORT).show()
        }
    }

    fun requestAndConnect() {
        val granted = requiredPermissions.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (granted) {
            bleManager.startScanAndConnect()
        } else {
            permissionLauncher.launch(requiredPermissions)
        }
    }

    Scaffold(
        containerColor = BgDark,
        bottomBar = {
            NavigationBar(containerColor = CardDark) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.PlayArrow, contentDescription = "实时计数") },
                    label = { Text("实时计数") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.List, contentDescription = "训练历史") },
                    label = { Text("训练历史") }
                )
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            if (selectedTab == 0) {
                DashboardScreen(
                    uiState = bleUiState,
                    onToggleConnect = {
                        when (bleUiState.connectionState) {
                            BleConnectionState.CONNECTED -> bleManager.disconnect()
                            BleConnectionState.IDLE -> requestAndConnect()
                            else -> {}
                        }
                    },
                    onNextGroup = {
                        if (!bleManager.sendCommand("NEXT")) {
                            Toast.makeText(context, "指令发送失败", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onResetAll = {
                        if (bleManager.sendCommand("RESET")) {
                            bleManager.resetLocalMaxPeak()
                            Toast.makeText(context, "已清零", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "清零失败", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onSaveSession = { resetAfter ->
                        val a = bleUiState.archer
                        sessions = storage.addSession(
                            totalArrows = a.totalArrows,
                            groupCount = a.groupIndex,
                            maxPeakG = maxOf(a.maxPeakG, a.lastPeakG)
                        )
                        if (resetAfter && bleUiState.connectionState == BleConnectionState.CONNECTED) {
                            bleManager.sendCommand("RESET")
                            bleManager.resetLocalMaxPeak()
                        }
                        Toast.makeText(context, "已保存至训练历史", Toast.LENGTH_SHORT).show()
                    },
                    onThresholdChange = { newVal ->
                        val cmd = String.format(Locale.US, "TH:%.1f", newVal)
                        if (bleManager.sendCommand(cmd)) {
                            Toast.makeText(
                                context,
                                String.format(Locale.US, "阈值已设为 %.1fG", newVal),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    onGroupTargetChange = { target ->
                        if (bleManager.sendCommand("GT:$target")) {
                            val tip = if (target == 0) "已关闭满组提醒" else "满组设为 $target 箭"
                            Toast.makeText(context, tip, Toast.LENGTH_SHORT).show()
                        }
                    },
                    onMuteChange = { muted ->
                        if (bleManager.sendCommand("MUTE:${if (muted) 1 else 0}")) {
                            Toast.makeText(
                                context,
                                if (muted) "已开启静音" else "已开启声音",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                )
            } else {
                HistoryScreen(
                    sessions = sessions,
                    onDelete = { id ->
                        sessions = storage.deleteSession(id)
                    }
                )
            }
        }
    }
}

@Composable
fun DashboardScreen(
    uiState: BleUiState,
    onToggleConnect: () -> Unit,
    onNextGroup: () -> Unit,
    onResetAll: () -> Unit,
    onSaveSession: (Boolean) -> Unit,
    onThresholdChange: (Float) -> Unit,
    onGroupTargetChange: (Int) -> Unit,
    onMuteChange: (Boolean) -> Unit
) {
    val archer = uiState.archer
    val isConnected = uiState.connectionState == BleConnectionState.CONNECTED
    val isBusy = uiState.connectionState == BleConnectionState.SCANNING ||
        uiState.connectionState == BleConnectionState.CONNECTING

    var showResetDialog by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var sliderThreshold by remember { mutableFloatStateOf(archer.thresholdG) }

    LaunchedEffect(archer.thresholdG) {
        sliderThreshold = archer.thresholdG
    }

    val statusDotColor = when (uiState.connectionState) {
        BleConnectionState.CONNECTED -> AccentGreen
        BleConnectionState.SCANNING, BleConnectionState.CONNECTING -> AccentAmber
        BleConnectionState.IDLE -> TextMuted
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 标题与电量
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "HiArcher",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            if (isConnected) {
                val batText = if (archer.batteryPct >= 0) "电量 ${archer.batteryPct}%" else "USB 供电"
                val batColor = when {
                    archer.batteryPct in 0..20 -> AccentRed
                    archer.batteryPct > 20 -> AccentGreen
                    else -> AccentCyan
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(batColor.copy(alpha = 0.18f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(text = batText, color = batColor, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        // BLE 连接状态卡
        Card(
            colors = CardDefaults.cardColors(containerColor = CardDark),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(statusDotColor)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = uiState.statusMsg,
                        color = Color.White,
                        fontSize = 14.sp
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = onToggleConnect,
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isConnected) AccentRed.copy(alpha = 0.85f) else AccentCyan
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = when (uiState.connectionState) {
                            BleConnectionState.CONNECTED -> "断开"
                            BleConnectionState.SCANNING -> "搜索中"
                            BleConnectionState.CONNECTING -> "连接中"
                            BleConnectionState.IDLE -> "连接设备"
                        },
                        color = if (isConnected) Color.White else BgDark,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // 核心实时计数大卡片
        Card(
            colors = CardDefaults.cardColors(containerColor = CardDark),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "第 ${archer.groupIndex} 组 · 本组箭数",
                    color = TextMuted,
                    fontSize = 14.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "${archer.groupArrows}",
                        fontSize = 72.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AccentCyan,
                        lineHeight = 76.sp
                    )
                    if (archer.groupTarget > 0) {
                        Text(
                            text = " / ${archer.groupTarget}",
                            fontSize = 24.sp,
                            color = TextMuted,
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                    }
                }

                if (archer.groupTarget > 0) {
                    Spacer(modifier = Modifier.height(8.dp))
                    val progress = (archer.groupArrows.toFloat() / archer.groupTarget).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = if (archer.groupArrows >= archer.groupTarget) AccentGreen else AccentCyan,
                        trackColor = BgDark
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    MetricItem(label = "累计总箭数", value = "${archer.totalArrows}")
                    MetricItem(
                        label = "最近峰值",
                        value = String.format(Locale.US, "%.1fG", archer.lastPeakG)
                    )
                    MetricItem(
                        label = "本次最高",
                        value = String.format(Locale.US, "%.1fG", archer.maxPeakG)
                    )
                }
            }
        }

        // 操作按钮行
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onNextGroup,
                enabled = isConnected,
                modifier = Modifier.weight(1f).height(48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AccentCyan)
            ) {
                Text("下一组", color = BgDark, fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = { showSaveDialog = true },
                enabled = archer.totalArrows > 0,
                modifier = Modifier.weight(1f).height(48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AccentGreen)
            ) {
                Text("保存训练", color = BgDark, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = { showResetDialog = true },
                enabled = isConnected,
                modifier = Modifier.height(48.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("清零", color = AccentRed)
            }
        }

        // 设备参数设置卡
        Card(
            colors = CardDefaults.cardColors(containerColor = CardDark),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "设备设置",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )

                // 撒放触发阈值
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("撒放识别阈值", color = TextMuted, fontSize = 14.sp)
                        Text(
                            text = String.format(Locale.US, "%.1f G", sliderThreshold),
                            color = AccentCyan,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Slider(
                        value = sliderThreshold,
                        onValueChange = { sliderThreshold = (it * 2f).roundToInt() / 2f },
                        onValueChangeFinished = {
                            if (isConnected) onThresholdChange(sliderThreshold)
                        },
                        valueRange = 1.0f..15.0f,
                        enabled = isConnected
                    )
                }

                // 满组提醒目标
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("满组提醒目标", color = TextMuted, fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to "关闭", 3 to "3箭", 6 to "6箭", 12 to "12箭").forEach { (valInt, label) ->
                            FilterChip(
                                selected = archer.groupTarget == valInt,
                                onClick = { if (isConnected) onGroupTargetChange(valInt) },
                                enabled = isConnected,
                                label = { Text(label) }
                            )
                        }
                    }
                }

                // 蜂鸣器静音
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("蜂鸣器静音", color = Color.White, fontSize = 14.sp)
                        Text("物理静音开关开启时同样生效", color = TextMuted, fontSize = 12.sp)
                    }
                    Switch(
                        checked = archer.muted,
                        onCheckedChange = { if (isConnected) onMuteChange(it) },
                        enabled = isConnected
                    )
                }
            }
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("确认清零") },
            text = { Text("将清空 ESP32 上的本组与累计箭数，是否继续？") },
            confirmButton = {
                TextButton(onClick = {
                    showResetDialog = false
                    onResetAll()
                }) {
                    Text("确认清零", color = AccentRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("取消")
                }
            }
        )
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("保存本次训练") },
            text = {
                Text("本次累计 ${archer.totalArrows} 箭（共 ${archer.groupIndex} 组）。保存后是否顺便清零设备计数？")
            },
            confirmButton = {
                TextButton(onClick = {
                    showSaveDialog = false
                    onSaveSession(true)
                }) {
                    Text("保存并清零", color = AccentCyan)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showSaveDialog = false
                    onSaveSession(false)
                }) {
                    Text("仅保存")
                }
            }
        )
    }
}

@Composable
private fun MetricItem(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = value, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Spacer(modifier = Modifier.height(2.dp))
        Text(text = label, fontSize = 12.sp, color = TextMuted)
    }
}

@Composable
fun HistoryScreen(
    sessions: List<TrainingSession>,
    onDelete: (String) -> Unit
) {
    val careerArrows = sessions.sumOf { it.totalArrows }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "训练历史",
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = CardDark),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                MetricItem(label = "生涯累计箭数", value = "$careerArrows")
                MetricItem(label = "训练次数", value = "${sessions.size}")
            }
        }

        if (sessions.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text("暂无训练记录，射完后可在看板点击「保存训练」", color = TextMuted, fontSize = 14.sp)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(sessions, key = { it.id }) { session ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardDark),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = "${session.totalArrows} 箭 · ${session.groupCount} 组",
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AccentCyan
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "${session.timeText}  |  最高峰值 ${session.maxPeakG}G",
                                    fontSize = 12.sp,
                                    color = TextMuted
                                )
                            }
                            IconButton(onClick = { onDelete(session.id) }) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "删除",
                                    tint = TextMuted
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
