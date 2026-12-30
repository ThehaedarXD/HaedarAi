package ir.haedar.ai

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private lateinit var status: TextView
    private lateinit var transcript: TextView
    private lateinit var answer: TextView
    private lateinit var tts: TextToSpeech
    private var recognizer: SpeechRecognizer? = null
    private val executor = Executors.newSingleThreadExecutor()
    private val history = JSONArray()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        buildUi()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 10)
        }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 48, 28, 24)
        }
        status = TextView(this).apply { text = "Haedar AI • آماده"; textSize = 16f }
        transcript = TextView(this).apply { text = "برای صحبت، دکمه میکروفون را بزنید."; textSize = 18f; setPadding(0, 32, 0, 20) }
        answer = TextView(this).apply { textSize = 17f; setPadding(0, 16, 0, 24) }
        val mic = Button(this).apply {
            text = "🎙 صحبت با Haedar AI"
            setOnClickListener { startListening() }
        }
        val read = Button(this).apply {
            text = "خواندن آخرین پاسخ"
            setOnClickListener { if (answer.text.isNotBlank()) tts.speak(answer.text.toString(), TextToSpeech.QUEUE_FLUSH, null, "haedar-answer") }
        }
        root.addView(status)
        root.addView(transcript)
        root.addView(answer)
        root.addView(mic)
        root.addView(read)
        setContentView(root)
    }

    private fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.text = "سرویس تشخیص گفتار روی گوشی در دسترس نیست."
            return
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { sr ->
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { status.text = "گوش می‌دهم..." }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { status.text = "در حال پردازش..." }
                override fun onError(error: Int) { status.text = "تشخیص صدا ناموفق بود؛ دوباره تلاش کنید." }
                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (text.isNotBlank()) {
                        transcript.text = "شما: $text"
                        sendMessage(text)
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            sr.startListening(intent)
        }
    }

    private fun sendMessage(message: String) {
        status.text = "در حال دریافت پاسخ از سرور..."
        executor.execute {
            try {
                val connection = (URL(BuildConfig.BASE_URL.trimEnd('/') + "/v1/chat").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 80000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
                val payload = JSONObject().put("message", message).put("history", history).toString()
                connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val response = stream.bufferedReader().use { it.readText() }
                if (code !in 200..299) throw IllegalStateException(JSONObject(response).optString("error", "Server error"))
                val reply = JSONObject(response).getString("reply")
                history.put(JSONObject().put("role", "user").put("content", message))
                history.put(JSONObject().put("role", "assistant").put("content", reply))
                runOnUiThread {
                    answer.text = reply
                    status.text = "Haedar AI آماده است"
                    tts.speak(reply, TextToSpeech.QUEUE_FLUSH, null, "haedar-reply")
                    handleLocalCommand(message)
                }
                connection.disconnect()
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "خطا: ${e.message ?: "اتصال برقرار نشد"}"
                    tts.speak("اتصال به سرور برقرار نشد", TextToSpeech.QUEUE_FLUSH, null, "haedar-error")
                }
            }
        }
    }

    private fun handleLocalCommand(text: String) {
        val normalized = text.lowercase(Locale.ROOT)
        if (normalized.contains("youtube") || normalized.contains("یوتیوب")) {
            val launch = packageManager.getLaunchIntentForPackage("com.google.android.youtube")
            if (launch != null) startActivity(launch)
            else Toast.makeText(this, "یوتیوب نصب نیست.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onInit(statusCode: Int) {
        if (statusCode == TextToSpeech.SUCCESS) {
            tts.language = Locale.getDefault()
        }
    }

    override fun onDestroy() {
        recognizer?.destroy()
        tts.stop()
        tts.shutdown()
        executor.shutdown()
        super.onDestroy()
    }
}
