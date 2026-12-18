package com.hiarcher.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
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
import androidx.compose.material3.OutlinedTextField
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
import androidx.core.content.FileProvider
import java.io.File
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
    private lateinit var sampleStorage: SampleStorage

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        bleManager = BleManager(applicationContext)
        storage = SessionStorage(applicationContext)
        sampleStorage = SampleStorage(applicationContext)

        setContent {
            MaterialTheme(colorScheme = HiArcherDarkScheme) {
                Surface(modifier = Modifier.fillMaxSize(), color = BgDark) {
                    HiArcherApp(
                        bleManager = bleManager,
                        storage = storage,
                        sampleStorage = sampleStorage
                    )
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
fun HiArcherApp(
    bleManager: BleManager,
    storage: SessionStorage,
    sampleStorage: SampleStorage
) {
    val context = LocalContext.current
    val bleUiState by bleManager.uiState.collectAsState()
    var selectedTab by remember { mutableIntStateOf(0) }
    var sessions by remember { mutableStateOf(storage.getSessions()) }
    var sampleRecords by remember { mutableStateOf(sampleStorage.getRecords()) }
    var inspectingTitle by remember { mutableStateOf("") }
    var inspectingSubtitle by remember { mutableStateOf("") }
    var inspectingData by remember { mutableStateOf<RecordedSampleData?>(null) }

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
                    icon = { Icon(Icons.Default.AddCircle, contentDescription = "样本采集") },
                    label = { Text("样本采集") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.List, contentDescription = "训练历史") },
                    label = { Text("训练历史") }
                )
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            when (selectedTab) {
                0 -> DashboardScreen(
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

                1 -> SampleCaptureScreen(
                    uiState = bleUiState,
                    records = sampleRecords,
                    onUpdateConfig = { cd, dur ->
                        if (bleManager.sendRecConfig(cd, dur)) {
                            Toast.makeText(context, "已同步：倒计时 ${cd}s / 录制 ${dur}s", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onStartRecord = { cd, dur ->
                        if (!bleManager.startRecording(cd, dur)) {
                            Toast.makeText(context, "触发录制失败，请检查蓝牙连接", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onStopRecord = {
                        bleManager.stopRecording()
                    },
                    onShareSingle = { record ->
                        val f = sampleStorage.getCsvFile(record)
                        if (f != null) {
                            shareFile(context, f, "text/csv", "分享样本 ${record.fileName}")
                        } else {
                            Toast.makeText(context, "样本文件不存在", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onExportAll = {
                        val zip = sampleStorage.exportAllAsZip()
                        if (zip != null) {
                            shareFile(context, zip, "application/zip", "导出全部样本 ZIP")
                        } else {
                            Toast.makeText(context, "暂无可导出的样本", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onDeleteRecord = { id ->
                        sampleRecords = sampleStorage.deleteRecord(id)
                    },
                    onOpenRecord = { record ->
                        val loaded = sampleStorage.loadSampleData(record)
                        if (loaded != null) {
                            val tag = if (record.isPositive) "正样本" else "负样本"
                            inspectingTitle = "$tag · ${if (record.note.isNotEmpty()) record.note else "无备注"}"
                            inspectingSubtitle = "${record.timeText}  |  ${record.fileName}"
                            inspectingData = loaded
                        } else {
                            Toast.makeText(context, "读取样本 CSV 失败", Toast.LENGTH_SHORT).show()
                        }
                    }
                )

                else -> HistoryScreen(
                    sessions = sessions,
                    onDelete = { id ->
                        sessions = storage.deleteSession(id)
                    }
                )
            }
        }
    }

    // 无论停留在哪个 Tab，只要回传完成就立刻弹出样本打标弹窗
    val pending = bleUiState.recording.pendingSample
    if (pending != null) {
        SampleTagDialog(
            sample = pending,
            thresholdG = bleUiState.archer.thresholdG,
            onInspectChart = {
                inspectingTitle = "本次新采集样本（未保存）"
                inspectingSubtitle = "${pending.frames.size} 帧 · ${pending.sampleRateHz}Hz"
                inspectingData = pending
            },
            onSave = { isPositive, note ->
                sampleRecords = sampleStorage.saveSample(pending, isPositive, note)
                bleManager.clearPendingSample()
                Toast.makeText(
                    context,
                    if (isPositive) "已保存正样本" else "已保存负样本",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onDiscard = {
                bleManager.clearPendingSample()
                Toast.makeText(context, "已丢弃本次样本", Toast.LENGTH_SHORT).show()
            }
        )
    }

    val chartData = inspectingData
    if (chartData != null) {
        SampleChartFullScreenDialog(
            title = inspectingTitle,
            subtitle = inspectingSubtitle,
            data = chartData,
            thresholdG = bleUiState.archer.thresholdG,
            onDismiss = { inspectingData = null }
        )
    }
}

private fun shareFile(context: Context, file: File, mimeType: String, title: String) {
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, title))
    } catch (e: Exception) {
        Toast.makeText(context, "分享失败: ${e.message}", Toast.LENGTH_SHORT).show()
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

@Composable
fun SampleCaptureScreen(
    uiState: BleUiState,
    records: List<SampleRecord>,
    onUpdateConfig: (Int, Int) -> Unit,
    onStartRecord: (Int, Int) -> Unit,
    onStopRecord: () -> Unit,
    onShareSingle: (SampleRecord) -> Unit,
    onExportAll: () -> Unit,
    onDeleteRecord: (Long) -> Unit,
    onOpenRecord: (SampleRecord) -> Unit
) {
    val isConnected = uiState.connectionState == BleConnectionState.CONNECTED
    val rec = uiState.recording
    val isRecordingFlow = rec.stage != RecordingStage.IDLE

    var countdownSec by remember { mutableIntStateOf(uiState.archer.recCountdownSec) }
    var durationSec by remember { mutableIntStateOf(uiState.archer.recDurationSec) }

    LaunchedEffect(uiState.archer.recCountdownSec, uiState.archer.recDurationSec) {
        countdownSec = uiState.archer.recCountdownSec
        durationSec = uiState.archer.recDurationSec
    }

    val posCount = records.count { it.isPositive }
    val negCount = records.size - posCount

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "六轴样本采集",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            OutlinedButton(
                onClick = onExportAll,
                enabled = records.isNotEmpty(),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = "导出全部",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("导出 ZIP (${records.size})")
            }
        }

        // 录制参数与触发控制卡
        Card(
            colors = CardDefaults.cardColors(containerColor = CardDark),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!isConnected) {
                    Text(
                        text = "未连接 HiArcher：请先在「实时计数」页连接蓝牙后再录制样本",
                        color = AccentAmber,
                        fontSize = 13.sp
                    )
                } else {
                    Text(
                        text = "已连接 · 支持点击下方按钮或按弓上按键三击触发（200Hz 六轴）",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                }

                // 倒计时时长
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("准备倒计时", color = TextMuted, fontSize = 14.sp)
                        Text("${countdownSec} 秒", color = AccentCyan, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = countdownSec.toFloat(),
                        onValueChange = { countdownSec = it.roundToInt() },
                        onValueChangeFinished = {
                            if (isConnected) onUpdateConfig(countdownSec, durationSec)
                        },
                        valueRange = 0f..15f,
                        steps = 14,
                        enabled = isConnected && !isRecordingFlow
                    )
                }

                // 录制窗口时长
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("采集窗口时长", color = TextMuted, fontSize = 14.sp)
                        Text("${durationSec} 秒 (${durationSec * 200} 帧)", color = AccentCyan, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = durationSec.toFloat(),
                        onValueChange = { durationSec = it.roundToInt() },
                        onValueChangeFinished = {
                            if (isConnected) onUpdateConfig(countdownSec, durationSec)
                        },
                        valueRange = 3f..15f,
                        steps = 11,
                        enabled = isConnected && !isRecordingFlow
                    )
                }

                // 状态提示与进度条
                if (isRecordingFlow || rec.message.isNotEmpty()) {
                    val bannerColor = when (rec.stage) {
                        RecordingStage.COUNTDOWN -> AccentAmber
                        RecordingStage.RECORDING -> AccentRed
                        RecordingStage.UPLOADING -> AccentCyan
                        RecordingStage.IDLE -> AccentGreen
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = rec.message,
                            color = bannerColor,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (rec.stage == RecordingStage.UPLOADING && rec.expectedFrames > 0) {
                            val pct = (rec.receivedFrames.toFloat() / rec.expectedFrames).coerceIn(0f, 1f)
                            LinearProgressIndicator(
                                progress = { pct },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = AccentCyan,
                                trackColor = BgDark
                            )
                        } else if (rec.stage == RecordingStage.RECORDING) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = AccentRed,
                                trackColor = BgDark
                            )
                        }
                    }
                }

                // 主操作按钮
                if (!isRecordingFlow) {
                    Button(
                        onClick = { onStartRecord(countdownSec, durationSec) },
                        enabled = isConnected,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan)
                    ) {
                        Text(
                            text = "录制样本（倒计时 ${countdownSec}s + 采集 ${durationSec}s）",
                            color = BgDark,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    OutlinedButton(
                        onClick = onStopRecord,
                        enabled = rec.stage != RecordingStage.UPLOADING,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = if (rec.stage == RecordingStage.UPLOADING) "正在回传数据，请勿断开..." else "取消本次录制",
                            color = AccentRed,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // 样本统计标题
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "已保存样本（正 $posCount / 负 $negCount）",
                color = TextMuted,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "点击任意样本可看六轴曲线",
                color = AccentCyan,
                fontSize = 12.sp
            )
        }

        // 已采集样本列表
        if (records.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "暂无样本，建议采集 5~10 组正常撒放 + 3~5 组负样本",
                    color = TextMuted,
                    fontSize = 13.sp
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(records, key = { it.id }) { item ->
                    val badgeColor = if (item.isPositive) AccentGreen else AccentAmber
                    val badgeText = if (item.isPositive) "正样本" else "负样本"
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardDark),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenRecord(item) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(badgeColor.copy(alpha = 0.2f))
                                            .padding(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = badgeText,
                                            color = badgeColor,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        text = if (item.note.isNotEmpty()) item.note else "无备注",
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "${item.timeText}  |  峰值 ${String.format(Locale.US, "%.2f", item.peakG)}G  |  ${item.frameCount} 帧",
                                    color = TextMuted,
                                    fontSize = 12.sp
                                )
                            }
                            Row {
                                IconButton(onClick = { onShareSingle(item) }) {
                                    Icon(
                                        imageVector = Icons.Default.Share,
                                        contentDescription = "分享 CSV",
                                        tint = AccentCyan
                                    )
                                }
                                IconButton(onClick = { onDeleteRecord(item.id) }) {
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SampleTagDialog(
    sample: RecordedSampleData,
    thresholdG: Float,
    onInspectChart: () -> Unit,
    onSave: (Boolean, String) -> Unit,
    onDiscard: () -> Unit
) {
    var isPositive by remember { mutableStateOf(true) }
    var note by remember { mutableStateOf("") }

    val quickNotes = if (isPositive) {
        listOf("正常满拉距", "轻拉/短拉距", "快速撒放", "正常射箭")
    } else {
        listOf("放弓上支架", "搭箭磕碰", "拉满收弓不放", "轻敲/拍弓把", "举弓晃动")
    }

    AlertDialog(
        onDismissRequest = { /* 防止误点外部丢失辛苦录制的样本 */ },
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("样本接收完成", fontSize = 18.sp)
                TextButton(onClick = onInspectChart) {
                    Text("全屏看曲线 >", color = AccentCyan, fontWeight = FontWeight.Bold)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "收到 ${sample.frames.size}/${sample.expectedFrames} 帧 (${sample.sampleRateHz}Hz) · 窗口峰值 ${String.format(Locale.US, "%.2f", sample.peakG)}G",
                    color = AccentCyan,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )

                // 内嵌实时缩略波形预览，点击即可全屏查看
                MiniImpactPreviewChart(
                    data = sample,
                    thresholdG = thresholdG,
                    modifier = Modifier.clickable { onInspectChart() }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = isPositive,
                        onClick = { isPositive = true },
                        label = { Text("正样本 (真撒放)") },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = !isPositive,
                        onClick = { isPositive = false },
                        label = { Text("负样本 (干扰)") },
                        modifier = Modifier.weight(1f)
                    )
                }

                Text(
                    text = if (isPositive) "快捷备注（点击填入）：" else "请选择或填写干扰类型：",
                    color = TextMuted,
                    fontSize = 12.sp
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    quickNotes.forEach { tag ->
                        FilterChip(
                            selected = note == tag,
                            onClick = { note = tag },
                            label = { Text(tag, fontSize = 12.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（如具体动作、拉距或干扰说明）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(isPositive, note) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isPositive) AccentGreen else AccentAmber
                )
            ) {
                Text("保存样本", color = BgDark, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDiscard) {
                Text("丢弃", color = AccentRed)
            }
        }
    )
}
