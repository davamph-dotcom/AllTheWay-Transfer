package com.davide.allthewaytransfer

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Surface
import com.davide.allthewaytransfer.shizuku.ShizukuManager
import com.davide.allthewaytransfer.ui.App
import com.davide.allthewaytransfer.ui.FileTransferInbox

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        AppLog.init(this)
        ShizukuManager.init(this)
        FileTransferInbox.accept(this, intent)
        setContent {
            // Tema/palette/vetro gestiti in App(); superficie trasparente per lo sfondo vetro.
            Surface(color = androidx.compose.ui.graphics.Color.Transparent) { App() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        FileTransferInbox.accept(this, intent)
    }

    override fun onResume() { super.onResume(); ShizukuManager.refresh() }
    override fun onDestroy() { ShizukuManager.release(); super.onDestroy() }
}
