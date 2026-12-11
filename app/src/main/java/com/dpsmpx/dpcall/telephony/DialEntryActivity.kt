// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.telephony

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.dpsmpx.dpcall.archive.DialEntryInput
import com.dpsmpx.dpcall.ui.theme.DPCallTheme

/** Internal ACTION_DIAL entry, not exported or advertised as a role candidate.
 * Prefill is inert. All actual calls still require user action in system dialer. */
class DialEntryActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if(intent.action!=Intent.ACTION_DIAL){finish();return}
        val data=intent.data
        val initial=DialEntryInput.initial(data!=null,data?.scheme,data?.schemeSpecificPart,data?.fragment!=null)
        if(initial==null){finish();return}
        setContent{DPCallTheme{SimDialDialog(initial,onDismiss={finish()})}}
    }
}
