@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.redesocialfrontend.clipsnap.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import kotlin.math.sqrt

private val SUGGESTED_CATEGORIES = listOf("gaming", "fps", "rpg", "sports", "racing", "funny", "tutorial")

@Composable
fun PublishClipScreen(
    viewModel: ClipViewModel,
    userToken: String?,
    onClipPublished: () -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val isPublishing by viewModel.isPublishing.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()

    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var isLiveRecording by remember { mutableStateOf(false) }
    var pendingCaptureUri by remember { mutableStateOf<Uri?>(null) }
    var durationSeconds by remember { mutableStateOf<Double?>(null) }
    var titleText by remember { mutableStateOf("") }
    var categoryText by remember { mutableStateOf("") }
    var descriptionText by remember { mutableStateOf("") }

    // ---------- Acelerómetro ----------
    val accelerometer = remember { AccelerometerRecorder(context) }
    val liveAccel by accelerometer.current
    DisposableEffect(Unit) {
        accelerometer.start()
        onDispose { accelerometer.stop() }
    }

    // ---------- GPS ----------
    var location by remember { mutableStateOf<Location?>(null) }
    var locationStatus by remember { mutableStateOf("A obter localização…") }
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.any { it }) {
            fetchLocation(context) { loc ->
                location = loc
                locationStatus = if (loc == null) "Localização indisponível" else "Localização obtida"
            }
        } else {
            locationStatus = "Permissão de localização negada (o clip é publicado sem GPS)"
        }
    }
    LaunchedEffect(Unit) {
        if (hasLocationPermission(context)) {
            fetchLocation(context) { loc ->
                location = loc
                locationStatus = if (loc == null) "Localização indisponível" else "Localização obtida"
            }
        } else {
            locationPermissionLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            )
        }
    }

    // ---------- Vídeo: galeria (dados locais) ou câmara (gravação ao vivo) ----------
    LaunchedEffect(selectedUri) {
        val uri = selectedUri
        if (uri != null) {
            durationSeconds = readDurationSecondsAsync(context, uri)
        } else {
            durationSeconds = null
        }
    }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedUri = uri
            isLiveRecording = false
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CaptureVideo()
    ) { success ->
        val uri = pendingCaptureUri
        if (success && uri != null) {
            selectedUri = uri
            isLiveRecording = true
        }
        accelerometer.markRecordingEnd()
    }

    Scaffold(
        containerColor = Color(0xFF121212),
        topBar = {
            TopAppBar(
                title = { Text("Publicar Clip", color = Color.White) },
                navigationIcon = {
                    TextButton(onClick = onCancel) {
                        Text("← Feed", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF1E1E1E))
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF121212))
                .padding(paddingValues)
                .imePadding()
                .navigationBarsPadding()
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Escolha do vídeo
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF282828)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = when {
                            selectedUri == null -> "Grava ou escolhe o vídeo a publicar"
                            isLiveRecording -> "✓ Vídeo gravado com a câmara"
                            else -> "✓ Vídeo selecionado da galeria"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                    durationSeconds?.let {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Duração: %.1f s".format(it), style = MaterialTheme.typography.bodySmall, color = Color.LightGray)
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            val uri = createCaptureUri(context)
                            pendingCaptureUri = uri
                            accelerometer.markRecordingStart()
                            try {
                                cameraLauncher.launch(uri)
                            } catch (_: ActivityNotFoundException) {
                                viewModel.reportError("Não foi encontrada nenhuma app de câmara.")
                            }
                        }) { Text("🎥 Gravar") }
                        OutlinedButton(onClick = { videoPickerLauncher.launch("video/*") }) {
                            Text("📁 Galeria", color = Color.White)
                        }
                    }
                }
            }

            // Dados dos sensores que vão ser anexados ao clip
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF282828)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Sensores", style = MaterialTheme.typography.titleSmall, color = Color.White)
                    val loc = location
                    Text(
                        text = if (loc != null) "📍 %.5f, %.5f (±%.0f m)".format(loc.latitude, loc.longitude, loc.accuracy)
                               else "📍 $locationStatus",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.LightGray
                    )
                    Text(
                        text = if (accelerometer.isAvailable)
                            "📈 Acelerómetro x=%.2f y=%.2f z=%.2f".format(liveAccel[0], liveAccel[1], liveAccel[2])
                        else "📈 Acelerómetro indisponível neste dispositivo",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.LightGray
                    )
                }
            }

            val fieldColors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = Color.Gray
            )

            OutlinedTextField(
                value = titleText,
                onValueChange = { titleText = it },
                label = { Text("Título", color = Color.Gray) },
                placeholder = { Text("Ex: O meu melhor golo", color = Color.Gray) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                colors = fieldColors
            )

            OutlinedTextField(
                value = categoryText,
                onValueChange = { categoryText = it },
                label = { Text("Categoria", color = Color.Gray) },
                placeholder = { Text("Ex: gaming, sports...", color = Color.Gray) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                colors = fieldColors
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SUGGESTED_CATEGORIES.forEach { category ->
                    FilterChip(
                        selected = categoryText == category,
                        onClick = { categoryText = category },
                        label = { Text(category) }
                    )
                }
            }

            OutlinedTextField(
                value = descriptionText,
                onValueChange = { descriptionText = it },
                label = { Text("Descrição", color = Color.Gray) },
                placeholder = { Text("Escreve uma breve descrição...", color = Color.Gray) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 5,
                colors = fieldColors
            )

            errorMessage?.let {
                Text(it, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodySmall)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f),
                    enabled = !isPublishing
                ) {
                    Text("Cancelar", color = Color.White)
                }

                Button(
                    onClick = {
                        val uri = selectedUri
                        if (uri != null && titleText.isNotBlank() && categoryText.isNotBlank()) {
                            val loc = location
                            viewModel.publishClip(
                                context = context,
                                videoUri = uri,
                                title = titleText.trim(),
                                category = categoryText.trim().lowercase(),
                                description = descriptionText.trim(),
                                userToken = userToken,
                                metadata = RecordingMetadata(
                                    durationSeconds = durationSeconds?.takeIf { it > 0 },
                                    latitude = loc?.latitude,
                                    longitude = loc?.longitude,
                                    sensorDataJson = buildSensorJson(isLiveRecording, loc, accelerometer)
                                ),
                                onSuccess = onClipPublished
                            )
                        }
                    },
                    modifier = Modifier.weight(1f),
                    enabled = selectedUri != null && titleText.isNotBlank() && categoryText.isNotBlank() && !isPublishing
                ) {
                    if (isPublishing) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                    } else {
                        Text("Publicar")
                    }
                }
            }
        }
    }
}

/**
 * Lê o acelerómetro enquanto o ecrã de publicação está aberto e guarda um resumo
 * (amostras, magnitude média e máxima) para anexar ao clip como `sensorData`.
 */
private class AccelerometerRecorder(context: Context) : SensorEventListener {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val sensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    val isAvailable get() = sensor != null

    val current = mutableStateOf(floatArrayOf(0f, 0f, 0f))
    private var sampleCount = 0
    private var magnitudeSum = 0.0
    private var maxMagnitude = 0.0
    var atRecordingStart: FloatArray? = null
        private set
    var atRecordingEnd: FloatArray? = null
        private set

    fun start() {
        sensor?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
    }

    fun stop() = sensorManager.unregisterListener(this)

    fun markRecordingStart() {
        atRecordingStart = current.value.copyOf()
    }

    fun markRecordingEnd() {
        atRecordingEnd = current.value.copyOf()
    }

    override fun onSensorChanged(event: SensorEvent) {
        val values = event.values.copyOf(3)
        val magnitude = sqrt((values[0] * values[0] + values[1] * values[1] + values[2] * values[2]).toDouble())
        sampleCount++
        magnitudeSum += magnitude
        if (magnitude > maxMagnitude) maxMagnitude = magnitude
        current.value = values
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    fun toJson(): JSONObject? {
        if (!isAvailable || sampleCount == 0) return null
        fun vec(v: FloatArray) = JSONObject().put("x", v[0].toDouble()).put("y", v[1].toDouble()).put("z", v[2].toDouble())
        return JSONObject()
            .put("samples", sampleCount)
            .put("avgMagnitude", magnitudeSum / sampleCount)
            .put("maxMagnitude", maxMagnitude)
            .put("last", vec(current.value))
            .apply {
                atRecordingStart?.let { put("recordingStart", vec(it)) }
                atRecordingEnd?.let { put("recordingEnd", vec(it)) }
            }
    }
}

private fun buildSensorJson(isLiveRecording: Boolean, location: Location?, accelerometer: AccelerometerRecorder): String {
    val json = JSONObject().put("source", if (isLiveRecording) "camera" else "gallery")
    accelerometer.toJson()?.let { json.put("accelerometer", it) }
    location?.let {
        json.put("location", JSONObject().put("accuracy", it.accuracy.toDouble()).put("provider", it.provider ?: "unknown"))
    }
    return json.toString()
}

private fun hasLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

/** Usa a última localização conhecida; se não houver, pede uma atualização única ao GPS/rede. */
@SuppressLint("MissingPermission")
private fun fetchLocation(context: Context, onResult: (Location?) -> Unit) {
    if (!hasLocationPermission(context)) return onResult(null)
    val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        .filter { runCatching { locationManager.isProviderEnabled(it) }.getOrDefault(false) }

    val lastKnown = providers.mapNotNull { runCatching { locationManager.getLastKnownLocation(it) }.getOrNull() }
        .maxByOrNull { it.time }
    if (lastKnown != null) return onResult(lastKnown)

    val provider = providers.firstOrNull() ?: return onResult(null)
    val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            locationManager.removeUpdates(this)
            onResult(location)
        }
    }
    locationManager.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
}

private suspend fun readDurationSecondsAsync(context: Context, uri: Uri): Double? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    val retriever = MediaMetadataRetriever()
    try {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            retriever.setDataSource(pfd.fileDescriptor)
        } ?: retriever.setDataSource(context, uri)
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.div(1000.0)
    } catch (_: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

/** Ficheiro temporário onde a app de câmara grava o vídeo (partilhado via FileProvider). */
private fun createCaptureUri(context: Context): Uri {
    val dir = File(context.cacheDir, "videos").apply { mkdirs() }
    val file = File(dir, "rec_${System.currentTimeMillis()}.mp4")
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}
