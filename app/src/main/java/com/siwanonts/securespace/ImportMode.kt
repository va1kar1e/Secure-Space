package com.siwanonts.securespace

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.ContentValues
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile

/** รายการไฟล์ที่นำเข้าแล้ว (อยู่ใน Download/SecureSpaceImport ของ workspace) */
data class ImportedFile(val uri: Uri, val name: String, val isApk: Boolean)

/** ผลการนำเข้า: จำนวนไฟล์ที่สำเร็จ/ล้มเหลว และขนาดรวม */
data class ImportResult(val ok: Int, val failed: Int, val bytes: Long)

/**
 * โหมดนำเข้าไฟล์ — เปิดช่องนำเข้าชั่วคราว (ปลดกฎ "ห้ามแชร์เข้า" และ "ห้ามติดตั้งนอก Store")
 * แล้วคืนกฎเดิมอัตโนมัติเมื่อหมดเวลาหรือกดปิด
 */
object ImportMode {
    const val ROOT = "Download/SecureSpaceImport"
    private const val MINUTES = 15L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("import_mode", Context.MODE_PRIVATE)

    fun isOn(ctx: Context) = System.currentTimeMillis() < prefs(ctx).getLong("until", 0)

    fun remainingMinutes(ctx: Context): Long =
        ((prefs(ctx).getLong("until", 0) - System.currentTimeMillis()) / 60_000).coerceAtLeast(0) + 1

    fun enable(ctx: Context) {
        val p = prefs(ctx)
        if (!isOn(ctx)) {
            // จำค่าเดิมไว้คืนทีหลัง (ถ้าผู้ใช้เคยปิดกฎเองไว้ จะไม่ถูกเปิดเอง)
            p.edit()
                .putBoolean("prev_share", Policy.isOn(ctx, Rule.NO_SHARE_IN))
                .putBoolean("prev_unknown", Policy.isOn(ctx, Rule.NO_UNKNOWN))
                .apply()
        }
        Policy.set(ctx, Rule.NO_SHARE_IN, false)
        Policy.set(ctx, Rule.NO_UNKNOWN, false)
        setReceiving(ctx, true)
        val until = System.currentTimeMillis() + MINUTES * 60_000
        p.edit().putLong("until", until).apply()
        ctx.getSystemService(AlarmManager::class.java)
            .setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, until, alarmIntent(ctx))
    }

    fun disable(ctx: Context) {
        val p = prefs(ctx)
        if (p.getLong("until", 0) == 0L) return
        Policy.set(ctx, Rule.NO_SHARE_IN, p.getBoolean("prev_share", true))
        Policy.set(ctx, Rule.NO_UNKNOWN, p.getBoolean("prev_unknown", true))
        setReceiving(ctx, false)
        p.edit().putLong("until", 0).apply()
        ctx.getSystemService(AlarmManager::class.java).cancel(alarmIntent(ctx))
    }

    /** เรียกตอนเปิดแอป: ถ้าหมดเวลาแล้วแต่ alarm ยังไม่ทำงาน ให้คืนกฎเดี๋ยวนั้น */
    fun expireIfNeeded(ctx: Context) {
        val until = prefs(ctx).getLong("until", 0)
        if (until != 0L && System.currentTimeMillis() >= until) disable(ctx)
    }

    /** เปิด/ปิดทางรับไฟล์จากโปรไฟล์ส่วนตัว: ตัวรับ (ReceiveActivity) + ตัวกรอง intent ข้ามโปรไฟล์ */
    private fun setReceiving(ctx: Context, on: Boolean) {
        runCatching {
            ctx.packageManager.setComponentEnabledSetting(
                ComponentName(ctx, ReceiveActivity::class.java),
                if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
        val d = ctx.getSystemService(DevicePolicyManager::class.java)
        val a = Policy.admin(ctx)
        runCatching { d.clearCrossProfileIntentFilters(a) }
        if (on) for (action in listOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)) runCatching {
            d.addCrossProfileIntentFilter(
                a,
                IntentFilter(action).apply { addCategory(Intent.CATEGORY_DEFAULT); addDataType("*/*") },
                DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED,
            )
        }
    }

    /** นำเข้าไฟล์ที่ส่งมาจากโปรไฟล์ส่วนตัว; rels[i] = โฟลเดอร์ย่อยสัมพัทธ์ของไฟล์ลำดับที่ i (ถ้ามี) */
    fun importShared(ctx: Context, uris: List<Uri>, rels: Array<String>?): ImportResult {
        var ok = 0; var failed = 0; var bytes = 0L
        uris.forEachIndexed { i, u ->
            val rel = rels?.getOrNull(i)?.takeIf { it.isNotBlank() }
            val n = copyOne(ctx, u, displayName(ctx, u), if (rel == null) ROOT else "$ROOT/$rel")
            if (n >= 0) { ok++; bytes += n } else failed++
        }
        return ImportResult(ok, failed, bytes)
    }

    private fun alarmIntent(ctx: Context) = PendingIntent.getBroadcast(
        ctx, 1, Intent(ctx, ImportExpiryReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    // ---------------------------------------------------------------- นำเข้า

    fun importFiles(ctx: Context, uris: List<Uri>, progress: (Int) -> Unit): ImportResult {
        var ok = 0; var failed = 0; var bytes = 0L
        for (u in uris) {
            val n = copyOne(ctx, u, displayName(ctx, u), ROOT)
            if (n >= 0) { ok++; bytes += n } else failed++
            progress(ok + failed)
        }
        return ImportResult(ok, failed, bytes)
    }

    fun importTree(ctx: Context, tree: Uri, progress: (Int) -> Unit): ImportResult {
        val root = DocumentFile.fromTreeUri(ctx, tree) ?: return ImportResult(0, 1, 0)
        var ok = 0; var failed = 0; var bytes = 0L
        fun walk(dir: DocumentFile, rel: String) {
            for (f in dir.listFiles()) {
                val name = f.name ?: continue
                if (f.isDirectory) walk(f, "$rel/$name")
                else {
                    val n = copyOne(ctx, f.uri, name, rel)
                    if (n >= 0) { ok++; bytes += n } else failed++
                    progress(ok + failed)
                }
            }
        }
        walk(root, "$ROOT/${root.name ?: "folder"}")
        return ImportResult(ok, failed, bytes)
    }

    /** คัดลอกไฟล์เดียวเข้า Download/... คืนขนาดไบต์ หรือ -1 ถ้าล้มเหลว */
    private fun copyOne(ctx: Context, src: Uri, name: String, relPath: String): Long = runCatching {
        val cr = ctx.contentResolver
        val ext = name.substringAfterLast('.', "").lowercase()
        val mime = (if (ext == "apk") "application/vnd.android.package-archive" else null)
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: cr.getType(src) ?: "application/octet-stream"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, relPath)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val dest = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
        try {
            val n = cr.openInputStream(src)!!.use { input ->
                cr.openOutputStream(dest)!!.use { out -> input.copyTo(out) }
            }
            cr.update(dest, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            n
        } catch (e: Exception) {
            cr.delete(dest, null, null)
            throw e
        }
    }.getOrDefault(-1L)

    private fun displayName(ctx: Context, uri: Uri): String =
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: uri.lastPathSegment ?: "file"

    /** APK ที่นำเข้ามาแล้ว (ล่าสุดก่อน) */
    fun listApks(ctx: Context): List<ImportedFile> {
        val out = mutableListOf<ImportedFile>()
        ctx.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME),
            "${MediaStore.Downloads.RELATIVE_PATH} LIKE ? AND ${MediaStore.Downloads.DISPLAY_NAME} LIKE ?",
            arrayOf("$ROOT%", "%.apk"),
            "${MediaStore.Downloads.DATE_ADDED} DESC",
        )?.use { c ->
            while (c.moveToNext() && out.size < 20) {
                out += ImportedFile(
                    ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0)),
                    c.getString(1), true,
                )
            }
        }
        return out
    }

    /** เปิดตัวติดตั้ง APK; ถ้ายังไม่ได้อนุญาตแอปนี้ติดตั้งแอปนอก Store จะพาไปหน้าอนุญาตก่อน */
    fun install(ctx: Context, apk: ImportedFile): String {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(
                Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return "อนุญาตให้ Secure Space ติดตั้งแอป แล้วกดติดตั้งอีกครั้ง"
        }
        @Suppress("DEPRECATION")
        ctx.startActivity(
            Intent(Intent.ACTION_INSTALL_PACKAGE).setData(apk.uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return "เปิดตัวติดตั้งแล้ว"
    }
}

class ImportExpiryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Policy.inWorkspace(context)) ImportMode.disable(context)
    }
}
