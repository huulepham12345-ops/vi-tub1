package vn.vietsub

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.widget.*

class MainActivity : Activity() {
    private lateinit var japanese: CheckBox
    private lateinit var dub: CheckBox

    private lateinit var key: EditText

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 160, 48, 48) }
        japanese = CheckBox(this).apply { text = "Video tiếng Nhật (bỏ chọn = tiếng Anh)" }
        dub = CheckBox(this).apply { text = "Lồng tiếng Việt" }
        val prefs = getPreferences(MODE_PRIVATE)
        key = EditText(this).apply {
            hint = "Khóa DeepL API (dịch thẳng Nhật → Việt)"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("key", ""))
        }
        root.addView(japanese); root.addView(dub); root.addView(key)
        root.addView(Button(this).apply { text = "Bắt đầu"; setOnClickListener { start() } })
        root.addView(Button(this).apply {
            text = "Dừng"
            setOnClickListener { stopService(Intent(this@MainActivity, CaptureService::class.java)) }
        })
        setContentView(root)
    }

    private fun start() {
        val need = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) need += Manifest.permission.POST_NOTIFICATIONS
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(need.toTypedArray(), 1); return
        }
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))); return
        }
        startActivityForResult(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent(), 2)
    }

    @Deprecated("")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        if (req != 2 || res != RESULT_OK || data == null) return
        getPreferences(MODE_PRIVATE).edit().putString("key", key.text.toString().trim()).apply()
        startForegroundService(Intent(this, CaptureService::class.java)
            .putExtra("code", res).putExtra("data", data)
            .putExtra("lang", if (japanese.isChecked) "ja-JP" else "en-US")
            .putExtra("dub", dub.isChecked).putExtra("key", key.text.toString()))
        moveTaskToBack(true)
    }
}
