package com.siwanonts.securespace

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Process
import android.os.UserHandle
import android.os.UserManager

/** กฎความปลอดภัยที่ผู้ใช้เปิด/ปิดได้ภายใน workspace */
enum class Rule(val title: String, val desc: String, val defaultOn: Boolean = true) {
    NO_CAPTURE("ห้ามจับภาพหน้าจอ", "บล็อก screenshot / screen record ของแอปใน workspace"),
    NO_CLIPBOARD("ห้าม copy-paste ข้ามโปรไฟล์", "ข้อความที่คัดลอกใน workspace วางนอกไม่ได้ และกลับกัน"),
    NO_SHARE_IN("ห้ามแชร์ไฟล์เข้า workspace", "แอปส่วนตัวส่งไฟล์เข้ามาไม่ได้ (กันมัลแวร์/ไฟล์ปนเปื้อน)"),
    NO_UNKNOWN("ห้ามติดตั้งแอปนอก Store", "บล็อกการติดตั้ง APK จากแหล่งที่ไม่รู้จักใน workspace"),
    NO_CAMERA("ปิดกล้อง", "แอปใน workspace เปิดกล้องไม่ได้", defaultOn = false),
    NO_MIC("ปิดไมโครโฟน", "ปิดเสียงไมค์ของแอปใน workspace (ผู้ใช้เปิดเองไม่ได้)", defaultOn = false),
}

data class AppItem(val pkg: String, val label: String, val hidden: Boolean)

object Policy {
    fun admin(ctx: Context) = ComponentName(ctx, SecureAdminReceiver::class.java)
    private fun dpm(ctx: Context) = ctx.getSystemService(DevicePolicyManager::class.java)

    /** true = แอปกำลังรันอยู่ใน Work Profile และเป็นผู้ดูแลของโปรไฟล์นั้น */
    fun inWorkspace(ctx: Context) = dpm(ctx).isProfileOwnerApp(ctx.packageName)

    fun applyDefaults(ctx: Context) {
        Rule.entries.filter { it.defaultOn }.forEach { set(ctx, it, true) }
    }

    private fun restriction(rule: Rule) = when (rule) {
        Rule.NO_CLIPBOARD -> UserManager.DISALLOW_CROSS_PROFILE_COPY_PASTE
        Rule.NO_SHARE_IN -> UserManager.DISALLOW_SHARE_INTO_MANAGED_PROFILE
        Rule.NO_UNKNOWN -> UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES
        Rule.NO_MIC -> UserManager.DISALLOW_UNMUTE_MICROPHONE
        Rule.NO_CAPTURE, Rule.NO_CAMERA -> null
    }

    fun isOn(ctx: Context, rule: Rule): Boolean {
        val d = dpm(ctx)
        val key = restriction(rule) ?: return when (rule) {
            Rule.NO_CAMERA -> d.getCameraDisabled(admin(ctx))
            else -> d.getScreenCaptureDisabled(admin(ctx))
        }
        return d.getUserRestrictions(admin(ctx)).getBoolean(key, false)
    }

    fun set(ctx: Context, rule: Rule, on: Boolean) {
        val d = dpm(ctx)
        val a = admin(ctx)
        val key = restriction(rule)
        when {
            rule == Rule.NO_CAMERA -> d.setCameraDisabled(a, on)
            key == null -> d.setScreenCaptureDisabled(a, on)
            on -> d.addUserRestriction(a, key)
            else -> d.clearUserRestriction(a, key)
        }
    }

    enum class LockLevel(val complexity: Int) {
        MEDIUM(DevicePolicyManager.PASSWORD_COMPLEXITY_MEDIUM),
        HIGH(DevicePolicyManager.PASSWORD_COMPLEXITY_HIGH),
    }

    /** true = workspace ใช้ล็อกเดียวกับเครื่องหลัก */
    fun isUnifiedLock(ctx: Context): Boolean = dpm(ctx).isUsingUnifiedPassword(admin(ctx))

    /** บังคับระดับล็อกขั้นต่ำของ workspace — ถ้าล็อกเครื่องไม่ผ่านเกณฑ์ ระบบจะต้องให้ตั้งล็อกงานแยก */
    fun requireLock(ctx: Context, level: LockLevel) {
        dpm(ctx).requiredPasswordComplexity = level.complexity
    }

    /** ระดับข้อบังคับล็อกที่ตั้งไว้ใน workspace (PASSWORD_COMPLEXITY_NONE = ไม่มี) */
    fun lockRequirement(ctx: Context): Int = dpm(ctx).requiredPasswordComplexity

    fun lockRequirementLabel(level: Int): String = when (level) {
        DevicePolicyManager.PASSWORD_COMPLEXITY_NONE -> "ไม่มี"
        DevicePolicyManager.PASSWORD_COMPLEXITY_LOW -> "ต่ำ"
        DevicePolicyManager.PASSWORD_COMPLEXITY_MEDIUM -> "กลาง"
        DevicePolicyManager.PASSWORD_COMPLEXITY_HIGH -> "สูง"
        else -> "ไม่ทราบ ($level)"
    }

    /** ล้างข้อบังคับระดับล็อก — ไม่ลบล็อกแยกที่ตั้งไว้แล้ว (ถ้าจะกลับไปใช้ล็อกเดียวกับเครื่อง ทำในหน้า Settings) */
    fun clearLockRequirement(ctx: Context) {
        dpm(ctx).requiredPasswordComplexity = DevicePolicyManager.PASSWORD_COMPLEXITY_NONE
    }

    /** ล็อก workspace ทันที (ถ้าตั้งล็อกแยกไว้จะล็อกเฉพาะ workspace) */
    fun lockNow(ctx: Context) {
        try {
            dpm(ctx).lockNow(DevicePolicyManager.FLAG_EVICT_CREDENTIAL_ENCRYPTION_KEY)
        } catch (_: SecurityException) {
            dpm(ctx).lockNow()
        }
    }

    /**
     * ปิด workspace ให้จบ: คืนกฎนำเข้า, หยุดทุกแอปในโปรไฟล์ (suspend แล้วคืน = บังคับหยุด + kill process),
     * ล็อก แล้วปิดแอปนี้เองให้ process ตาย — เรียกจาก background thread
     */
    fun shutDown(ctx: Context): Int {
        ImportMode.disable(ctx)
        val d = dpm(ctx); val a = admin(ctx)
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val pm = ctx.packageManager
        val withUi = pm.queryIntentActivities(launcher, 0).map { it.activityInfo.packageName }.toSet()
        val targets = pm.getInstalledApplications(0).map { it.packageName }
            .filter { it != ctx.packageName && (it in withUi || pm.getApplicationInfo(it, 0).flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0) }
        val am = ctx.getSystemService(android.app.ActivityManager::class.java)
        var stopped = 0
        if (targets.isNotEmpty()) {
            val arr = targets.toTypedArray()
            val failed = runCatching { d.setPackagesSuspended(a, arr, true) }.getOrDefault(arr).toSet()
            runCatching { d.setPackagesSuspended(a, arr, false) }
            stopped = arr.size - failed.size
            targets.forEach { runCatching { am.killBackgroundProcesses(it) } }
        }
        lockNow(ctx)
        return stopped
    }

    /** ลบ workspace ทั้งหมดพร้อมข้อมูล — เรียกได้เฉพาะตอนเป็น Profile Owner */
    fun wipeWorkspace(ctx: Context) = dpm(ctx).wipeData(0)

    // ---------- แอปใน workspace ----------

    /** แอปที่ผู้ใช้เปิดได้ในโปรไฟล์นี้ + แอปที่ซ่อนไว้ (ซ่อนแล้วระบบจะไม่คืนให้ จึงจำไว้เอง) */
    fun loadApps(ctx: Context): List<AppItem> {
        val pm = ctx.packageManager
        val d = dpm(ctx)
        val a = admin(ctx)
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val visible = pm.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName }
            .filter { it != ctx.packageName }
        val hidden = hiddenPrefs(ctx).getStringSet("pkgs", emptySet()).orEmpty()
            .filter { d.isApplicationHidden(a, it) }
        return (visible + hidden).distinct().map { p ->
            val label = try {
                val info = pm.getApplicationInfo(p, PackageManager.MATCH_UNINSTALLED_PACKAGES)
                pm.getApplicationLabel(info).toString()
            } catch (_: Exception) { p }
            AppItem(p, label, p in hidden)
        }.sortedBy { it.label.lowercase() }
    }

    fun setHidden(ctx: Context, pkg: String, hidden: Boolean) {
        dpm(ctx).setApplicationHidden(admin(ctx), pkg, hidden)
        val prefs = hiddenPrefs(ctx)
        val set = prefs.getStringSet("pkgs", emptySet()).orEmpty().toMutableSet()
        if (hidden) set += pkg else set -= pkg
        prefs.edit().putStringSet("pkgs", set).apply()
    }

    /** แอประบบที่แนะนำให้เปิดใช้ใน workspace (ไม่มีบนเครื่อง = ข้าม) */
    val suggested = listOf(
        "com.android.chrome" to "Chrome",
        "com.android.vending" to "Play Store",
        "com.google.android.documentsui" to "ไฟล์",
        "com.google.android.calculator" to "เครื่องคิดเลข",
        "com.google.android.contacts" to "รายชื่อผู้ติดต่อ",
    )

    /** คืนผลเป็นข้อความสำหรับแสดงผู้ใช้ */
    fun enableSystemApp(ctx: Context, pkg: String): String = try {
        dpm(ctx).enableSystemApp(admin(ctx), pkg)
        "เปิดใช้ $pkg แล้ว"
    } catch (e: IllegalArgumentException) {
        "ไม่พบ $pkg บนเครื่องนี้"
    } catch (e: SecurityException) {
        "ไม่มีสิทธิ์เปิดใช้ $pkg"
    }

    // ---------- ฝั่งส่วนตัว ----------

    /** โปรไฟล์ของผู้ใช้อื่นที่ซ้อนอยู่ (Work Profile) หรือ null ถ้ายังไม่สร้าง */
    fun workspaceHandle(ctx: Context): UserHandle? =
        ctx.getSystemService(UserManager::class.java).userProfiles
            .firstOrNull { it != Process.myUserHandle() }

    fun openWorkspaceApp(ctx: Context): Boolean {
        val handle = workspaceHandle(ctx) ?: return false
        val la = ctx.getSystemService(LauncherApps::class.java)
        val target = la.getActivityList(ctx.packageName, handle).firstOrNull() ?: return false
        la.startMainActivity(target.componentName, handle, null, null)
        return true
    }

    fun canProvision(ctx: Context): Boolean =
        dpm(ctx).isProvisioningAllowed(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE)

    fun provisionIntent(ctx: Context): Intent =
        Intent(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE)
            .putExtra(DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME, admin(ctx))

    private fun hiddenPrefs(ctx: Context) = ctx.getSharedPreferences("hidden", Context.MODE_PRIVATE)
}
