package com.siwanonts.securespace

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.Bundle

/** ระบบถามว่าจะ provision แบบไหน — ตอบ "Work Profile" */
class GetProvisioningModeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val result = Intent().putExtra(
            DevicePolicyManager.EXTRA_PROVISIONING_MODE,
            DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE,
        )
        setResult(RESULT_OK, result)
        finish()
    }
}

/** ระบบให้แอปตรวจ/ตั้งนโยบายก่อนจบ provisioning */
class PolicyComplianceActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Policy.applyDefaults(this)
        setResult(RESULT_OK)
        finish()
    }
}
