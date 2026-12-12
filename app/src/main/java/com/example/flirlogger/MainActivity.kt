package com.example.flirlogger

import android.net.Uri
import android.widget.Button
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import android.os.Bundle
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.flir.thermalsdk.ErrorCode
import com.flir.thermalsdk.androidsdk.ThermalSdkAndroid
import com.flir.thermalsdk.androidsdk.image.BitmapAndroid
import com.flir.thermalsdk.image.PaletteManager
import com.flir.thermalsdk.image.TemperatureUnit
import com.flir.thermalsdk.live.Camera
import com.flir.thermalsdk.live.CommunicationInterface
import com.flir.thermalsdk.live.ConnectParameters
import com.flir.thermalsdk.live.Identity
import com.flir.thermalsdk.live.discovery.DiscoveredCamera
import com.flir.thermalsdk.live.discovery.DiscoveryEventListener
import com.flir.thermalsdk.live.discovery.DiscoveryFactory
import com.flir.thermalsdk.live.streaming.Stream
import com.flir.thermalsdk.live.streaming.ThermalStreamer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.robinhood.spark.SparkAdapter
import com.robinhood.spark.SparkView

class MainActivity : AppCompatActivity() {

    // Change to CommunicationInterface.USB for physical FLIR One Pro
    //private val comm = CommunicationInterface.EMULATOR
    private val comm = CommunicationInterface.USB

    // Variables
    private lateinit var imageView: ImageView
    private lateinit var maxTempText: TextView
    private val sparkAdapter = TempSparkAdapter()
    private var camera: Camera? = null
    private var stream: Stream? = null
    private var connected = false

    // Launcher to save CSV
    private val saveCSVLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        uri?.let { writeCSV(it) }
    }

    // MAIN ENTRY
    override fun onCreate(savedInstanceState: Bundle?) {
        // Start layout
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        imageView = findViewById(R.id.thermalImageView)
        maxTempText = findViewById(R.id.maxTempText)
        val sparkView = findViewById<SparkView>(R.id.sparkview)
        sparkView.adapter = sparkAdapter

        // Start Thermal SDK
        ThermalSdkAndroid.init(applicationContext)

        // Camera found handling -> startStream
        DiscoveryFactory.getInstance().scan(object : DiscoveryEventListener {
            override fun onCameraFound(discoveredCamera: DiscoveredCamera) {
                if (connected) return
                connected = true
                DiscoveryFactory.getInstance().stop(comm)
                startStream(discoveredCamera.identity)
            }

            override fun onDiscoveryError(ci: CommunicationInterface, err: ErrorCode) {}
        }, comm)

        // Save Log button
        findViewById<Button>(R.id.saveLogButton).setOnClickListener {
            if (sparkAdapter.getLogs().isNotEmpty()) {
                saveCSVLauncher.launch("flir_log_${System.currentTimeMillis()}.csv")
            }
        }
    }


    private fun startStream(identity: Identity) {
        lifecycleScope.launch(Dispatchers.IO) {
            camera = Camera().apply {
                connect(identity, { connected = false }, ConnectParameters())
            }
            stream = camera?.streams?.firstOrNull { it.isThermal }
            val streamer = stream?.let { ThermalStreamer(it) } ?: return@launch

            stream?.start({
                streamer.update()

                // Bitmap
                val dc = streamer.image ?: return@start
                val bmp = BitmapAndroid.createBitmap(dc).bitMap

                // Temperature
                var maxVal: Double? = null
                streamer.withThermalImage { thermalImage ->
                    // Color Palette
                    thermalImage.palette = PaletteManager.getDefaultPalettes().firstOrNull {
                        it.name.equals("lava", ignoreCase = true)
                    } ?: PaletteManager.getDefaultPalettes().first()

                    // Temperature
                    thermalImage.temperatureUnit = TemperatureUnit.CELSIUS
                    maxVal = thermalImage.statistics?.max?.asCelsius()?.value
                }

                runOnUiThread {
                    imageView.setImageBitmap(bmp)
                    maxVal?.let { temp ->
                        maxTempText.text = "Max: $temp °C"
                        sparkAdapter.addPoint(temp.toFloat())
                    }
                }
            }, {})


        }
    }

    override fun onDestroy() {
        super.onDestroy()
        DiscoveryFactory.getInstance().stop(comm)
        stream?.stop()
        camera?.disconnect()
    }


    // Helper function to write out a CSV
    private fun writeCSV(uri: Uri) {
        val logs = sparkAdapter.getLogs()
        contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { out ->
            out.write("timestamp_ms,temp_celsius\n")
            logs.forEach { out.write("${it.timestampMs},${it.tempCelsius}\n") }
        }
        // Notification window
        Toast.makeText(this, "Saved ${logs.size} rows", Toast.LENGTH_SHORT).show()
    }
}

// robinhood SparkAdapter class
class TempSparkAdapter : SparkAdapter() {
    data class TempLogEntry(
        val timestampMs: Long,
        val tempCelsius: Float
    )

    private val displayPoints = ArrayList<Float>()
    private val fullLog = ArrayList<TempLogEntry>()

    fun addPoint(temp: Float, timestampMs: Long = System.currentTimeMillis()) {
        fullLog.add(TempLogEntry(timestampMs, temp))

        displayPoints.add(temp)
        if (displayPoints.size > 150) displayPoints.removeAt(0)

        notifyDataSetChanged()
    }

    fun getLogs(): List<TempLogEntry> = fullLog.toList()

    fun clear() {
        displayPoints.clear()
        fullLog.clear()
        notifyDataSetChanged()
    }

    override fun getCount(): Int = displayPoints.size
    override fun getItem(index: Int): Any = displayPoints[index]
    override fun getY(index: Int): Float = displayPoints[index]
}
