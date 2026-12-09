package com.siwanonts.securespace

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast

/** รับไฟล์ที่ส่งจากโปรไฟล์ส่วนตัวเข้ามาใน workspace (ใช้ได้เฉพาะตอนอยู่ในโหมดนำเข้า) */
class ReceiveActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Policy.inWorkspace(this) || !ImportMode.isOn(this)) {
            Toast.makeText(this, "เปิดโหมดนำเข้าไฟล์ใน workspace ก่อน", Toast.LENGTH_LONG).show()
            finish(); return
        }
        val uris = collect(intent)
        val rels = intent.getStringArrayExtra(EXTRA_PATHS)
        Toast.makeText(this, "กำลังนำเข้า ${uris.size} ไฟล์…", Toast.LENGTH_SHORT).show()
        Thread {
            val r = runCatching { ImportMode.importShared(this, uris, rels) }.getOrDefault(ImportResult(0, uris.size, 0))
            runOnUiThread {
                Toast.makeText(
                    this,
                    "นำเข้าแล้ว ${r.ok} ไฟล์" + if (r.failed > 0) " • ล้มเหลว ${r.failed}" else "",
                    Toast.LENGTH_LONG,
                ).show()
                finish()
            }
        }.start()
    }

    @Suppress("DEPRECATION")
    private fun collect(i: Intent): List<Uri> =
        if (i.action == Intent.ACTION_SEND) listOfNotNull(i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        else i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()

    companion object { const val EXTRA_PATHS = "ss_paths" }
}
