package com.siwanonts.securespace

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.PermissionInfo
import android.net.VpnService
import android.os.ParcelFileDescriptor
import java.io.FileInputStream

/**
 * โหมดทดสอบแอปเสี่ยง — ล็อก workspace ให้แอปที่ไม่ไว้ใจทำอะไรได้น้อยที่สุด
 * หมายเหตุ: ลดความเสี่ยงระดับแอป/ข้อมูล ไม่ใช่ sandbox กัน exploit ระดับ kernel
 */
object TestMode {
    private fun dpm(ctx: Context) = ctx.getSystemService(DevicePolicyManager::class.java)

    fun isOn(ctx: Context): Boolean {
        val a = Policy.admin(ctx)
        val d = dpm(ctx)
        return d.getPermissionPolicy(a) == DevicePolicyManager.PERMISSION_POLICY_AUTO_DENY
    }

    fun isNetCut(ctx: Context): Boolean =
        dpm(ctx).getAlwaysOnVpnPackage(Policy.admin(ctx)) == ctx.packageName

    /** คืนรายการขั้นตอนที่ล้มเหลว (ว่าง = สำเร็จทั้งหมด) */
    fun enable(ctx: Context, cutNet: Boolean): List<String> {
        val a = Policy.admin(ctx)
        val d = dpm(ctx)
        val failed = mutableListOf<String>()
        fun step(name: String, block: () -> Unit) {
            runCatching(block).onFailure { failed += "$name: ${it.javaClass.simpleName}" }
        }
        step("กฎความปลอดภัย") { Policy.applyDefaults(ctx) }
        step("ปฏิเสธสิทธิ์อัตโนมัติ") { d.setPermissionPolicy(a, DevicePolicyManager.PERMISSION_POLICY_AUTO_DENY) }
        step("เพิกถอนสิทธิ์ที่มีอยู่") { denyExisting(ctx) }
        if (cutNet) step("ตัดเน็ต") { setNetCut(ctx, true) }
        return failed
    }

    fun disable(ctx: Context): List<String> {
        val a = Policy.admin(ctx)
        val d = dpm(ctx)
        val failed = mutableListOf<String>()
        fun step(name: String, block: () -> Unit) {
            runCatching(block).onFailure { failed += "$name: ${it.javaClass.simpleName}" }
        }
        step("คืนนโยบายสิทธิ์") { d.setPermissionPolicy(a, DevicePolicyManager.PERMISSION_POLICY_PROMPT) }
        step("คืนสิทธิ์รายแอป") { resetGrants(ctx) }
        step("คืนเน็ต") { setNetCut(ctx, false) }
        return failed
    }

    /** VPN lockdown ที่ทิ้งทุกแพ็กเก็ต = แอปใน workspace ออกเน็ตไม่ได้เลย */
    fun setNetCut(ctx: Context, on: Boolean) {
        val d = dpm(ctx)
        val a = Policy.admin(ctx)
        if (on) d.setAlwaysOnVpnPackage(a, ctx.packageName, true) else d.setAlwaysOnVpnPackage(a, null, false)
    }

    private fun targets(ctx: Context) = Policy.loadApps(ctx).filter { !it.hidden }.map { it.pkg }

    private fun denyExisting(ctx: Context) {
        val pm = ctx.packageManager
        val d = dpm(ctx)
        val a = Policy.admin(ctx)
        for (pkg in targets(ctx)) {
            val info = runCatching {
                pm.getPackageInfo(pkg, android.content.pm.PackageManager.GET_PERMISSIONS)
            }.getOrNull() ?: continue
            info.requestedPermissions.orEmpty().forEach { perm ->
                val dangerous = runCatching {
                    pm.getPermissionInfo(perm, 0).protection == PermissionInfo.PROTECTION_DANGEROUS
                }.getOrDefault(false)
                if (dangerous) runCatching {
                    d.setPermissionGrantState(a, pkg, perm, DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED)
                }
            }
        }
    }

    private fun resetGrants(ctx: Context) {
        val pm = ctx.packageManager
        val d = dpm(ctx)
        val a = Policy.admin(ctx)
        for (pkg in targets(ctx)) {
            val info = runCatching {
                pm.getPackageInfo(pkg, android.content.pm.PackageManager.GET_PERMISSIONS)
            }.getOrNull() ?: continue
            info.requestedPermissions.orEmpty().forEach { perm ->
                runCatching {
                    d.setPermissionGrantState(a, pkg, perm, DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT)
                }
            }
        }
    }
}

/** VPN ที่รับทุกแพ็กเก็ตแล้วทิ้ง ใช้คู่กับ always-on + lockdown */
class BlackholeVpnService : VpnService() {
    private var tun: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: android.content.Intent?, flags: Int, startId: Int): Int {
        if (tun == null) {
            tun = Builder()
                .setSession("Secure Space Test Mode")
                .addAddress("10.255.255.1", 32)
                .addRoute("0.0.0.0", 0)
                .addAddress("fd00:255::1", 128)
                .addRoute("::", 0)
                .setBlocking(true)
                .establish()
            tun?.let { fd ->
                Thread {
                    val buf = ByteArray(32767)
                    runCatching {
                        FileInputStream(fd.fileDescriptor).use { while (it.read(buf) >= 0) { /* drop */ } }
                    }
                }.start()
            }
        }
        return START_STICKY
    }

    override fun onRevoke() { close(); super.onRevoke() }
    override fun onDestroy() { close(); super.onDestroy() }
    private fun close() { runCatching { tun?.close() }; tun = null }
}
