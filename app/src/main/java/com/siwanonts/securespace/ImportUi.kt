package com.siwanonts.securespace

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.documentfile.provider.DocumentFile
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val Blue = Color(0xFF306FC7)
private val Green = Color(0xFF43938F)
private val Red = Color(0xFFDA3832)

@Composable
fun ImportCard(tick: Int, refresh: () -> Unit) {
    val ctx = LocalContext.current
    val on = remember(tick) { ImportMode.isOn(ctx) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val apks = remember(tick, busy) { if (on) ImportMode.listApks(ctx) else emptyList() }

    fun run(label: String, job: ((Int) -> Unit) -> ImportResult) {
        busy = true; status = "กำลังนำเข้า$label…"
        val main = Handler(Looper.getMainLooper())
        Thread {
            val r = runCatching { job { n -> main.post { status = "กำลังนำเข้า$label… $n ไฟล์" } } }
                .getOrDefault(ImportResult(0, 1, 0))
            main.post {
                busy = false
                status = "นำเข้าแล้ว ${r.ok} ไฟล์ (${r.bytes / 1024} KB)" +
                    if (r.failed > 0) " • ล้มเหลว ${r.failed}" else ""
                refresh()
            }
        }.start()
    }

    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) run("ไฟล์") { p -> ImportMode.importFiles(ctx, uris, p) }
    }
    val pickTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        if (tree != null) run("โฟลเดอร์") { p -> ImportMode.importTree(ctx, tree, p) }
    }

    Card(colors = CardDefaults.cardColors(containerColor = if (on) Color(0xFFE3F1F0) else Color(0xFFEFEFEF))) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("โหมดนำเข้าไฟล์", fontWeight = FontWeight.Bold)
                    Text(
                        "เปิดช่องนำเข้าชั่วคราว (15 นาที) — ปลดกฎ \"ห้ามแชร์เข้า\" และ \"ห้ามติดตั้งนอก Store\" " +
                            "แล้วคืนกฎเดิมให้อัตโนมัติเมื่อหมดเวลา",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = on, enabled = !busy, onCheckedChange = {
                    if (it) ImportMode.enable(ctx) else ImportMode.disable(ctx)
                    refresh()
                })
            }
            if (on) {
                Text("เหลือประมาณ ${ImportMode.remainingMinutes(ctx)} นาที", color = Green,
                    style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { pickFiles.launch(arrayOf("*/*")) }, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Text("เลือกไฟล์")
                    }
                    OutlinedButton(onClick = { pickTree.launch(null) }, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Text("เลือกโฟลเดอร์")
                    }
                }
                Text(
                    "ไฟล์ทุกชนิดถูกคัดลอกไปที่ Download/SecureSpaceImport ใน workspace (โฟลเดอร์คงโครงสร้างเดิม)",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (status.isNotEmpty()) Text(status, color = Blue, style = MaterialTheme.typography.bodySmall)
                apks.forEach { apk ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(apk.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { toast(ctx, ImportMode.install(ctx, apk)) }) {
                            Text("ติดตั้ง", color = Red)
                        }
                    }
                }
            }
        }
    }
}

private fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()

/** ฝั่งส่วนตัว: เลือกไฟล์/โฟลเดอร์แล้วส่งเข้า workspace ผ่านตัวเลือกแชร์ (แท็บ Work) */
@Composable
fun SendCard() {
    val ctx = LocalContext.current
    var status by remember { mutableStateOf("") }
    val max = 500

    fun share(items: List<Pair<Uri, String>>) {
        if (items.isEmpty()) { status = "ไม่พบไฟล์"; return }
        val use = items.take(max)
        val uris = ArrayList(use.map { it.first })
        val clip = ClipData.newRawUri("files", uris[0]).also { c -> uris.drop(1).forEach { c.addItem(ClipData.Item(it)) } }
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            .putExtra(ReceiveActivity.EXTRA_PATHS, use.map { it.second }.toTypedArray())
            .also { it.clipData = clip }
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        status = "ส่ง ${use.size} ไฟล์" + if (items.size > max) " (จำกัด $max ไฟล์ ต่อครั้ง — เหลืออีก ${items.size - max})" else ""
        ctx.startActivity(Intent.createChooser(send, "ส่งเข้า Secure Space (เลือกแท็บ Work)"))
    }

    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) share(uris.map { it to "" })
    }
    val pickTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        if (tree == null) return@rememberLauncherForActivityResult
        status = "กำลังอ่านโฟลเดอร์…"
        val main = Handler(Looper.getMainLooper())
        Thread {
            val root = DocumentFile.fromTreeUri(ctx, tree)
            val out = mutableListOf<Pair<Uri, String>>()
            fun walk(d: DocumentFile, rel: String) {
                for (f in d.listFiles()) {
                    val n = f.name ?: continue
                    if (f.isDirectory) walk(f, "$rel/$n") else out += f.uri to rel
                }
            }
            if (root != null) walk(root, root.name ?: "folder")
            main.post { share(out) }
        }.start()
    }

    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFEAF1FB))) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("ส่งไฟล์/โฟลเดอร์เข้า Workspace", fontWeight = FontWeight.Bold)
            Text(
                "1) เปิด \"โหมดนำเข้าไฟล์\" ในหน้า Workspace ก่อน  2) เลือกไฟล์หรือโฟลเดอร์ที่นี่  " +
                    "3) ในหน้าต่างแชร์ เลือกแท็บ Work › Secure Space",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { pickFiles.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) { Text("เลือกไฟล์") }
                OutlinedButton(onClick = { pickTree.launch(null) }, modifier = Modifier.weight(1f)) { Text("เลือกโฟลเดอร์") }
            }
            if (status.isNotEmpty()) Text(status, color = Blue, style = MaterialTheme.typography.bodySmall)
        }
    }
}
