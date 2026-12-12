package com.example.flirlogger

import android.net.Uri
import android.widget.Button
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import android.os.Bundle
import android.content.res.ColorStateList
import android.graphics.Color
import android.widget.ImageView
import android.widget.TextView
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Spinner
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
    private lateinit var recordCountText: TextView
    private val sparkAdapter = TempSparkAdapter()
    private var selectedPaletteName = "Lava"
    private var isLogging = false
    private var lastLoggedTimeMs = 0L
    private lateinit var intervalInput: EditText
    private lateinit var saveLogButton: Button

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
        recordCountText = findViewById(R.id.recordCountText)
        val sparkView = findViewById<SparkView>(R.id.sparkview)
        sparkView.adapter = sparkAdapter
        intervalInput = findViewById(R.id.intervalInput)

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

        // Palette Dropdown
        val paletteSpinner = findViewById<Spinner>(R.id.paletteSpinner)
        val palettes = listOf("Lava", "Iron", "Rainbow", "Arctic", "Gray")
        paletteSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, palettes)
        paletteSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                selectedPaletteName = palettes[pos]
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        // Start / Stop button
        val toggleLogButton = findViewById<Button>(R.id.toggleLogButton)
        toggleLogButton.setOnClickListener {
            isLogging = !isLogging
            intervalInput.isEnabled = !isLogging
            if (isLogging) {
                toggleLogButton.text = "Stop Log"
                toggleLogButton.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#C62828")) // Red

                // Clear previous measurements upon restart
                sparkAdapter.clear()
                recordCountText.text = "0 Records"

                saveLogButton.isEnabled = false
                lastLoggedTimeMs = System.currentTimeMillis()
            } else {
                toggleLogButton.text = "Start Log"
                toggleLogButton.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#2E7D32")) // Green
                saveLogButton.isEnabled = sparkAdapter.getLogs().isNotEmpty()
            }
        }

        // Save Log button
        saveLogButton = findViewById(R.id.saveLogButton)
        saveLogButton.isEnabled = false
        saveLogButton.setOnClickListener {
            if (sparkAdapter.getLogs().isNotEmpty()) {
                saveCSVLauncher.launch("flir_log_${System.currentTimeMillis()}.csv")
            }
        }

    }


    private fun startStream(identity: Identity) {
        lifecycleScope.launch(Dispatchers.IO) {
            // Start the camera
            camera = Camera().apply {
                connect(identity, { connected = false }, ConnectParameters())
            }
            stream = camera?.streams?.firstOrNull { it.isThermal }
            val streamer = stream?.let { ThermalStreamer(it) } ?: return@launch

            // Start streamer
            stream?.start({
                var maxVal: Double? = null
                streamer.withThermalImage { thermalImage ->
                    thermalImage.palette = PaletteManager.getDefaultPalettes().firstOrNull {
                        it.name.equals(selectedPaletteName, ignoreCase = true)
                    } ?: PaletteManager.getDefaultPalettes().first()

                    thermalImage.temperatureUnit = TemperatureUnit.CELSIUS
                    maxVal = thermalImage.statistics?.max?.asCelsius()?.value
                }

                // Bitmap
                streamer.update()
                val dc = streamer.image ?: return@start
                val bmp = BitmapAndroid.createBitmap(dc).bitMap

                runOnUiThread {
                    imageView.setImageBitmap(bmp)
                    maxVal?.let { temp ->
                        maxTempText.text = "Max: ${"%.3f".format(temp)} °C"

                        if (isLogging) {
                            val now = System.currentTimeMillis()
                            val intervalMs = ((intervalInput.text.toString().toDoubleOrNull() ?: 0.5) * 1000).toLong()
                            if (now - lastLoggedTimeMs >= intervalMs) {
                                lastLoggedTimeMs = now
                                sparkAdapter.addPoint(temp.toFloat(), now)
                                recordCountText.text = "${sparkAdapter.getLogs().size} Records"
                            }
                        }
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
