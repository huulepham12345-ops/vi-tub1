package vn.vietsub

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.*
import android.media.*
import android.media.projection.*
import android.os.*
import android.speech.*
import android.speech.tts.*
import android.view.*
import android.widget.TextView
import com.google.mlkit.nl.translate.*
import java.io.OutputStream
import kotlin.concurrent.thread

class CaptureService : Service() {
    private val ui = Handler(Looper.getMainLooper())
    private var record: AudioRecord? = null
    private var projection: MediaProjection? = null
    private var recognizer: SpeechRecognizer? = null
    private var translator: Translator? = null
    private var tts: TextToSpeech? = null
    private var label: TextView? = null
    private var readFd: ParcelFileDescriptor? = null
    @Volatile private var pipe: OutputStream? = null
    @Volatile private var running = false
    private var lang = "en-US"
    private var dub = false
    private var pending = 0
    private var key = ""
    private val net = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val early = Logic.Early()
    private var context = ""
    private val voiceAttrs = AudioAttributes.Builder()
        // Không dùng USAGE_MEDIA để app không tự thu lại giọng lồng tiếng
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(voiceAttrs).build()

    override fun onBind(i: Intent?) = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i == null || i.action == "STOP" || running) {
            if (!running || i?.action == "STOP") stopSelf()
            return START_NOT_STICKY
        }
        lang = i.getStringExtra("lang") ?: "en-US"
        dub = i.getBooleanExtra("dub", false)
        key = i.getStringExtra("key").orEmpty().trim()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("c", "VietSub", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0,
            Intent(this, CaptureService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
        startForeground(1, Notification.Builder(this, "c").setContentTitle("VietSub đang dịch")
            .setContentText("Chạm để dừng").setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(stop).build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        running = true
        showOverlay()
        @Suppress("DEPRECATION")
        val data = i.getParcelableExtra<Intent>("data") ?: return fail("Thiếu quyền ghi âm thanh")
        projection = getSystemService(MediaProjectionManager::class.java)
            .getMediaProjection(i.getIntExtra("code", 0), data) ?: return fail("Không lấy được quyền")
        projection!!.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() = stopSelf()
        }, ui)
        if (dub) tts = TextToSpeech(this) { st ->
            if (st != TextToSpeech.SUCCESS || (tts?.setLanguage(java.util.Locale("vi", "VN")) ?: -2) < 0)
                show("Máy chưa có giọng đọc tiếng Việt, chỉ hiện phụ đề")
            tts?.setAudioAttributes(voiceAttrs)
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(u: String?) {}
                override fun onDone(u: String?) { ui.post { spoken() } }
                @Deprecated("") override fun onError(u: String?) { ui.post { spoken() } }
            })
        }
        if (direct()) begin() else {
            show("Đang tải bộ dịch (lần đầu cần mạng)…")
            translator = Translation.getClient(TranslatorOptions.Builder()
                .setSourceLanguage(lang.take(2)).setTargetLanguage("vi").build())
            translator!!.downloadModelIfNeeded()
                .addOnSuccessListener { if (running) begin() }
                .addOnFailureListener { show("Lỗi tải bộ dịch: ${it.message}") }
        }
        return START_NOT_STICKY
    }

    private fun fail(msg: String): Int {
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()
        stopSelf(); return START_NOT_STICKY
    }

    private fun begin() {
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            show("Máy không có bộ nhận dạng giọng nói trên thiết bị"); return
        }
        try {
            val config = AudioPlaybackCaptureConfiguration.Builder(projection!!)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build()
            record = AudioRecord.Builder().setAudioPlaybackCaptureConfig(config)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(16000)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(64000).build()
            record!!.startRecording()
        } catch (e: Exception) { show("Không thu được âm thanh: ${e.message}"); return }
        val r = record!!
        thread {
            val buf = ByteArray(3200)
            while (running) {
                val n = r.read(buf, 0, buf.size)
                if (n < 0) break
                try { pipe?.write(buf, 0, n) } catch (_: Exception) {}
            }
        }
        show("Đang nghe…")
        listen()
    }

    private fun listen() {
        if (!running) return
        early.final("")
        closePipe()
        recognizer?.destroy()
        val fds = ParcelFileDescriptor.createPipe()
        readFd = fds[0]
        pipe = ParcelFileDescriptor.AutoCloseOutputStream(fds[1])
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readFd)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000)
            .putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
        recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
        recognizer!!.setRecognitionListener(object : RecognitionListener {
            override fun onSegmentResults(b: Bundle) = heard(b)
            override fun onResults(b: Bundle) { heard(b); restart() }
            override fun onEndOfSegmentedSession() = restart()
            override fun onError(e: Int) {
                if (e == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) {
                    show("Đang yêu cầu tải gói giọng nói $lang. Tải xong hãy bấm Bắt đầu lại.")
                    recognizer?.triggerModelDownload(intent)
                } else {
                    if (e != SpeechRecognizer.ERROR_NO_MATCH && e != SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                        show("Lỗi nhận dạng $e, đang thử lại…")
                    restart()
                }
            }
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(b: Bundle?) {
                if (!direct()) return
                val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
                early.partial(t)?.let { send(it) }
            }
            override fun onEvent(t: Int, b: Bundle?) {}
        })
        recognizer!!.startListening(intent)
    }

    private val again = Runnable { listen() }
    private fun restart() { ui.removeCallbacks(again); ui.postDelayed(again, 300) }

    private fun heard(b: Bundle) {
        val text = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
        send(if (direct()) early.final(text) else text)
    }

    private fun direct() = lang == "ja-JP" && key.isNotEmpty()

    private fun send(text: String) = Logic.chunk(text).forEach { part ->
        if (!direct()) {
            translator?.translate(part)?.addOnSuccessListener { output(it) }
        } else {
            val before = context
            context = part
            net.execute {
                try {
                    val vi = deepl(part, before)
                    ui.post { output(vi) }
                } catch (e: Exception) { ui.post { show("Lỗi DeepL: ${e.message}") } }
            }
        }
    }

    /** DeepL nhận tiếng Nhật và trả thẳng tiếng Việt */
    private fun deepl(text: String, before: String): String {
        val host = if (key.endsWith(":fx")) "api-free.deepl.com" else "api.deepl.com"
        val c = java.net.URL("https://$host/v2/translate").openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 4000; c.readTimeout = 4000; c.doOutput = true
        c.setRequestProperty("Authorization", "DeepL-Auth-Key $key")
        fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
        c.outputStream.use { it.write("source_lang=JA&target_lang=VI&text=${enc(text)}&context=${enc(before)}".toByteArray()) }
        if (c.responseCode != 200) throw java.io.IOException("mã ${c.responseCode}")
        val body = c.inputStream.bufferedReader().use { it.readText() }
        return org.json.JSONObject(body).getJSONArray("translations").getJSONObject(0).getString("text")
    }

    private fun output(vi: String) {
        if (!running) return
        show(vi)
        val t = tts ?: return
        if (pending > 4) { t.stop(); pending = 0 } // bỏ câu cũ khi trễ quá
        getSystemService(AudioManager::class.java).requestAudioFocus(focus)
        t.setSpeechRate(Logic.rate(pending))
        if (t.speak(vi, TextToSpeech.QUEUE_ADD, null, "u${System.nanoTime()}") == TextToSpeech.SUCCESS) pending++
    }

    private fun spoken() {
        if (pending > 0) pending--
        if (pending == 0) getSystemService(AudioManager::class.java).abandonAudioFocusRequest(focus)
    }

    private fun showOverlay() {
        label = TextView(this).apply {
            setTextColor(Color.WHITE); setBackgroundColor(0xB0000000.toInt())
            textSize = 18f; gravity = Gravity.CENTER; setPadding(24, 12, 24, 12); maxLines = 4
        }
        val p = WindowManager.LayoutParams(-1, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.BOTTOM; y = 160; alpha = 0.8f }
        getSystemService(WindowManager::class.java).addView(label, p)
    }

    private fun show(s: String) { label?.text = s }
    private fun closePipe() {
        try { pipe?.close(); readFd?.close() } catch (_: Exception) {}
        pipe = null
    }

    override fun onDestroy() {
        running = false
        ui.removeCallbacks(again)
        closePipe()
        recognizer?.destroy(); record?.release(); projection?.stop()
        translator?.close(); net.shutdownNow(); tts?.shutdown()
        label?.let { getSystemService(WindowManager::class.java).removeView(it) }
        super.onDestroy()
    }
}
