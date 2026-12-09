package com.siwanonts.securespace

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent

/** ตัวแทน Profile Owner — ระบบเรียกเมื่อสร้าง Work Profile เสร็จ */
class SecureAdminReceiver : DeviceAdminReceiver() {

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        val admin = Policy.admin(context)
        dpm.setProfileName(admin, "Secure Space")
        Policy.applyDefaults(context)
        dpm.setProfileEnabled(admin)
        // เปิดหน้าจัดการภายใน workspace ให้ผู้ใช้เห็นทันที
        context.startActivity(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
