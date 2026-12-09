package com.siwanonts.securespace

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// สีธีมของแอป
private val Blue = Color(0xFF306FC7)
private val Yellow = Color(0xFFF6C24A)
private val Green = Color(0xFF43938F)
private val Red = Color(0xFFDA3832)

private val Scheme = lightColorScheme(
    primary = Blue, onPrimary = Color.White,
    secondary = Yellow, onSecondary = Color.Black,
    tertiary = Green, onTertiary = Color.White,
    error = Red, onError = Color.White,
)

class MainActivity : ComponentActivity() {
    /** เพิ่มค่าทุกครั้งที่กลับเข้าหน้า เพื่อให้ UI อ่านสถานะล่าสุดจากระบบ */
    private var tick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = Scheme) {
                if (Policy.inWorkspace(this)) WorkspaceScreen(tick) { tick++ }
                else PersonalScreen(tick) { tick++ }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (Policy.inWorkspace(this)) ImportMode.expireIfNeeded(this)
        tick++
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Frame(title: String, content: @Composable () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.SemiBold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Blue, titleContentColor = Color.White,
                ),
            )
        },
    ) { pad -> Column(Modifier.padding(pad).padding(16.dp)) { content() } }
}

// ---------------------------------------------------------------- ฝั่งส่วนตัว

@Composable
private fun PersonalScreen(tick: Int, refresh: () -> Unit) {
    val ctx = LocalContext.current
    val handle = remember(tick) { Policy.workspaceHandle(ctx) }
    val canCreate = remember(tick) { Policy.canProvision(ctx) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode != Activity.RESULT_OK) toast(ctx, "การสร้าง workspace ถูกยกเลิก")
        refresh()
    }

    Frame("Secure Space") {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFEAF1FB))) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.Shield, null, tint = if (handle != null) Green else Blue)
                    Text(
                        if (handle != null) "Workspace พร้อมใช้งาน" else "ยังไม่มี Workspace",
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    "แยกแอปและข้อมูลงาน/ส่วนตัวออกจากกันด้วย Android Work Profile " +
                        "แอปใน workspace จะมีไอคอนกระเป๋า และข้อมูลถูกแยกจากโปรไฟล์ส่วนตัว",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (handle == null) {
                Button(
                    onClick = { launcher.launch(Policy.provisionIntent(ctx)) },
                    enabled = canCreate,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("สร้าง Workspace") }
                if (!canCreate) Text(
                    "เครื่องนี้สร้าง Work Profile ไม่ได้ (มี Work Profile อยู่แล้ว หรือเครื่องไม่รองรับ)",
                    color = Red, style = MaterialTheme.typography.bodySmall,
                )
            } else {
                SendCard()
                Button(
                    onClick = { if (!Policy.openWorkspaceApp(ctx)) toast(ctx, "เปิดไม่สำเร็จ ลองเปิดจากแท็บงานใน launcher") },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Green),
                ) { Text("เปิดหน้าจัดการ Workspace") }
                Text(
                    "ลบ workspace: ตั้งค่า › รหัสผ่านและบัญชี › โปรไฟล์งาน › ลบโปรไฟล์งาน " +
                        "(แอปส่วนตัวสั่งลบเองไม่ได้ตามข้อกำหนดของ Android)",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

// ---------------------------------------------------------------- ฝั่ง Workspace

@Composable
private fun WorkspaceScreen(tick: Int, refresh: () -> Unit) {
    val ctx = LocalContext.current
    val apps = remember(tick) { Policy.loadApps(ctx) }
    var confirmWipe by remember { mutableStateOf(false) }
    var pickLock by remember { mutableStateOf(false) }
    val unified = remember(tick) { Policy.isUnifiedLock(ctx) }
    val lockReq = remember(tick) { Policy.lockRequirement(ctx) }

    Frame("Workspace") {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                var test by remember(tick) { mutableStateOf(TestMode.isOn(ctx)) }
                var cut by remember(tick) { mutableStateOf(if (test) TestMode.isNetCut(ctx) else true) }
                var busy by remember { mutableStateOf(false) }
                Card(colors = CardDefaults.cardColors(containerColor = if (test) Color(0xFFFDF1D6) else Color(0xFFEFEFEF))) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("โหมดทดสอบแอปเสี่ยง", fontWeight = FontWeight.Bold)
                                Text(
                                    "ปฏิเสธสิทธิ์อันตรายทุกอย่างอัตโนมัติ (กล้อง ไมค์ ตำแหน่ง ผู้ติดต่อ SMS) " +
                                        "และบังคับกฎความปลอดภัยหลัก 4 ข้อ",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Switch(checked = test, enabled = !busy, onCheckedChange = { on ->
                                // งานเพิกถอน/คืนสิทธิ์ช้า (ระบบรอผลทีละรายการ) ห้ามทำบน main thread
                                busy = true
                                Thread {
                                    val failed = if (on) TestMode.enable(ctx, cut) else TestMode.disable(ctx)
                                    Handler(Looper.getMainLooper()).post {
                                        busy = false
                                        toast(ctx, if (failed.isEmpty()) (if (on) "เปิดโหมดทดสอบแล้ว" else "ปิดโหมดทดสอบแล้ว")
                                        else "ทำไม่ครบ: ${failed.joinToString()}")
                                        refresh()
                                    }
                                }.start()
                            })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("ตัดเน็ตทั้งหมด (VPN lockdown)", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = cut, enabled = !busy, onCheckedChange = { on ->
                                cut = on
                                if (test) runCatching { TestMode.setNetCut(ctx, on) }
                                    .onFailure { toast(ctx, "ตั้งค่าเน็ตไม่สำเร็จ: ${it.javaClass.simpleName}") }
                                refresh()
                            })
                        }
                        if (busy) Text("กำลังตั้งค่า… (อาจใช้เวลาสักครู่)", color = Green,
                            style = MaterialTheme.typography.bodySmall)
                        Text(
                            "ลดความเสี่ยงระดับแอปและข้อมูล แต่ไม่ใช่ sandbox กัน exploit ระดับ kernel — " +
                                "มัลแวร์จริงควรทดสอบบน emulator หรือเครื่องแยก",
                            style = MaterialTheme.typography.bodySmall, color = Red,
                        )
                    }
                }
            }
            item { ImportCard(tick, refresh) }
            item { SectionTitle("ล็อกและความปลอดภัย") }
            item {
                Text(
                    if (unified) "ล็อก workspace: ใช้ร่วมกับเครื่อง (ล็อกพร้อมกัน)" else "ล็อก workspace: แยกจากเครื่องแล้ว",
                    style = MaterialTheme.typography.bodySmall, color = if (unified) Red else Green,
                )
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        Thread {
                            val n = Policy.shutDown(ctx)
                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                android.widget.Toast.makeText(ctx, "หยุด $n แอป แล้วล็อก", android.widget.Toast.LENGTH_SHORT).show()
                                (ctx as? android.app.Activity)?.finishAndRemoveTask()
                                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 800)
                            }
                        }.start()
                    }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Lock, null); Text("  ล็อกและปิดให้จบ")
                    }
                    OutlinedButton(
                        onClick = { pickLock = true },
                        modifier = Modifier.weight(1f),
                    ) { Text("ตั้งล็อกแยก") }
                }
            }
            if (lockReq != android.app.admin.DevicePolicyManager.PASSWORD_COMPLEXITY_NONE) item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("ข้อบังคับล็อกขั้นต่ำ: ${Policy.lockRequirementLabel(lockReq)}",
                        Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = {
                        runCatching { Policy.clearLockRequirement(ctx) }
                            .onSuccess { toast(ctx, "ล้างข้อบังคับล็อกแล้ว (ล็อกที่ตั้งไว้ยังอยู่)") }
                            .onFailure { toast(ctx, "ล้างไม่สำเร็จ: ${it.javaClass.simpleName}") }
                        refresh()
                    }) { Text("ล้างข้อบังคับ", color = Red) }
                }
            }
            items(Rule.entries) { rule ->
                var on by remember(tick, rule) { mutableStateOf(Policy.isOn(ctx, rule)) }
                Card {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(rule.title, fontWeight = FontWeight.Medium)
                            Text(rule.desc, style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = on, onCheckedChange = {
                            on = it
                            Policy.set(ctx, rule, it)
                        })
                    }
                }
            }

            item { SectionTitle("เพิ่มแอประบบเข้า workspace") }
            items(Policy.suggested) { (pkg, name) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f))
                    OutlinedButton(onClick = {
                        toast(ctx, Policy.enableSystemApp(ctx, pkg)); refresh()
                    }) { Text("เปิดใช้") }
                }
            }

            item { SectionTitle("แอปใน workspace (${apps.size})") }
            if (apps.isEmpty()) item { Text("ยังไม่มีแอป — เพิ่มจากด้านบนหรือติดตั้งผ่าน Play Store ใน workspace") }
            items(apps, key = { it.pkg }) { app ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(app.label)
                        Text(app.pkg, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { Policy.setHidden(ctx, app.pkg, !app.hidden); refresh() }) {
                        Text(if (app.hidden) "แสดง" else "ซ่อน", color = if (app.hidden) Green else Blue)
                    }
                }
            }

            item { SectionTitle("พื้นที่อันตราย") }
            item {
                Button(
                    onClick = { confirmWipe = true },
                    colors = ButtonDefaults.buttonColors(containerColor = Red),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("ลบ Workspace พร้อมข้อมูลทั้งหมด") }
            }
        }
    }

    if (pickLock) AlertDialog(
        onDismissRequest = { pickLock = false },
        title = { Text("ตั้งล็อกแยกสำหรับ workspace") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("เลือกความแข็งแรงขั้นต่ำของล็อกงาน ระบบจะให้ตั้งล็อกใหม่ที่ไม่ซ้ำกับล็อกเครื่อง " +
                    "(ระหว่างนั้น workspace อาจถูกพักจนกว่าจะตั้งเสร็จ)")
                TextButton(onClick = { pickLock = false; startSeparateLock(ctx, Policy.LockLevel.MEDIUM) }) {
                    Text("กลาง — PIN 4 หลักขึ้นไป ไม่เรียง/ไม่ซ้ำ")
                }
                TextButton(onClick = { pickLock = false; startSeparateLock(ctx, Policy.LockLevel.HIGH) }) {
                    Text("สูง — PIN 8 หลัก หรือรหัสผ่าน 6 ตัวขึ้นไป")
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { pickLock = false }) { Text("ยกเลิก") } },
    )

    if (confirmWipe) AlertDialog(
        onDismissRequest = { confirmWipe = false },
        title = { Text("ลบ Workspace?") },
        text = { Text("แอปและข้อมูลทั้งหมดใน workspace จะถูกลบถาวร กู้คืนไม่ได้") },
        confirmButton = {
            TextButton(onClick = { Policy.wipeWorkspace(ctx) }) { Text("ลบถาวร", color = Red) }
        },
        dismissButton = { TextButton(onClick = { confirmWipe = false }) { Text("ยกเลิก") } },
    )
}

@Composable
private fun SectionTitle(text: String) =
    Text(text, style = MaterialTheme.typography.titleSmall, color = Blue, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 8.dp))

private fun startSeparateLock(ctx: android.content.Context, level: Policy.LockLevel) {
    runCatching { Policy.requireLock(ctx, level) }
        .onFailure { toast(ctx, "ตั้งข้อบังคับล็อกไม่สำเร็จ: ${it.javaClass.simpleName}") }
    ctx.startActivity(Intent(DevicePolicyManager.ACTION_SET_NEW_PASSWORD))
}

private fun toast(ctx: android.content.Context, msg: String) =
    Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
