package com.example.yefri

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.UUID

// Paleta de colores idéntica a la imagen
val BgLight = Color(0xFFF7F9FC)
val CardWhite = Color(0xFFFFFFFF)
val NavyDark = Color(0xFF102542)
val NavyLight = Color(0xFF1D3557)
val BlueAccent = Color(0xFF2563EB)
val BlueSoftBg = Color(0xFFEFF6FF)
val TextPrimary = Color(0xFF0F172A)
val TextSecondary = Color(0xFF64748B)
val BorderSubtle = Color(0xFFE2E8F0)
val PillInactiveBg = Color(0xFFF1F5F9)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    background = BgLight,
                    surface = CardWhite,
                    primary = BlueAccent
                )
            ) {
                ControlAmbientalApp()
            }
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
fun ControlAmbientalApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Estados de navegación y Bluetooth
    var selectedTab by remember { mutableIntStateOf(0) }
    var isConnected by remember { mutableStateOf(false) }
    var connectedDeviceName by remember { mutableStateOf("Placa Arduino") }
    var showDeviceDialog by remember { mutableStateOf(false) }
    var pairedDevices by remember { mutableStateOf<List<BluetoothDevice>>(emptyList()) }

    var bluetoothSocket by remember { mutableStateOf<BluetoothSocket?>(null) }
    var outputStream by remember { mutableStateOf<OutputStream?>(null) }

    // Estados de sensores y actuadores sincronizados con Arduino
    var temperatura by remember { mutableStateOf("25,4") }
    var humedad by remember { mutableIntStateOf(58) }
    var modoAutomatico by remember { mutableStateOf(true) }
    var estadoVentilador by remember { mutableStateOf(false) }
    var estadoBomba by remember { mutableStateOf(false) }

    // Umbrales (coinciden con tus variables de Arduino)
    var tempUmbral by remember { mutableIntStateOf(28) }
    var humedadUmbral by remember { mutableIntStateOf(30) }

    val bluetoothManager = remember {
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    }
    val bluetoothAdapter: BluetoothAdapter? = bluetoothManager.adapter

    // Función para enviar comandos al Arduino
    fun sendCommand(cmd: String) {
        scope.launch(Dispatchers.IO) {
            try {
                outputStream?.write(cmd.toByteArray())
                outputStream?.flush()
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    isConnected = false
                    Toast.makeText(context, "Error de envío Bluetooth", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // Procesar trama entrante desde Arduino: "T:25.4,H:58,V:1,B:0,M:1"
    fun parseArduinoData(line: String) {
        try {
            val parts = line.trim().split(",")
            for (part in parts) {
                val kv = part.split(":")
                if (kv.size == 2) {
                    when (kv[0].trim()) {
                        "T" -> temperatura = kv[1].trim().replace(".", ",")
                        "H" -> humedad = kv[1].trim().toIntOrNull() ?: humedad
                        "V" -> estadoVentilador = kv[1].trim() == "1"
                        "B" -> estadoBomba = kv[1].trim() == "1"
                        "M" -> modoAutomatico = kv[1].trim() == "1"
                    }
                }
            }
        } catch (_: Exception) { }
    }

    // Conectar a dispositivo seleccionado (UUID estándar SPP HC-05 / HC-06)
    fun connectToDevice(device: BluetoothDevice) {
        val sppUuid = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        scope.launch(Dispatchers.IO) {
            try {
                bluetoothSocket?.close()
                val socket = device.createRfcommSocketToServiceRecord(sppUuid)
                bluetoothAdapter?.cancelDiscovery()
                socket.connect()

                bluetoothSocket = socket
                outputStream = socket.outputStream

                withContext(Dispatchers.Main) {
                    isConnected = true
                    connectedDeviceName = device.name ?: "Placa Arduino"
                    showDeviceDialog = false
                    Toast.makeText(context, "Conectado a $connectedDeviceName", Toast.LENGTH_SHORT).show()
                }

                // Hilo de lectura continua desde Arduino
                val reader = BufferedReader(InputStreamReader(socket.inputStream))
                while (isActive && socket.isConnected) {
                    val line = reader.readLine() ?: break
                    withContext(Dispatchers.Main) {
                        parseArduinoData(line)
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    isConnected = false
                    Toast.makeText(context, "No se pudo conectar al Arduino", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun loadPairedDevices() {
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled) {
            Toast.makeText(context, "Activa el Bluetooth del teléfono", Toast.LENGTH_SHORT).show()
            return
        }
        pairedDevices = bluetoothAdapter.bondedDevices?.toList() ?: emptyList()
        showDeviceDialog = true
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        if (perms.values.all { it }) {
            loadPairedDevices()
        } else {
            Toast.makeText(context, "Permiso Bluetooth requerido", Toast.LENGTH_SHORT).show()
        }
    }

    fun onBluetoothCardClick() {
        if (isConnected) {
            bluetoothSocket?.close()
            isConnected = false
            Toast.makeText(context, "Bluetooth desconectado", Toast.LENGTH_SHORT).show()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val hasConnect = ContextCompat.checkSelfPermission(
                context, Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasConnect) {
                permissionLauncher.launch(
                    arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
                )
                return
            }
        }
        loadPairedDevices()
    }

    // Diálogo para elegir HC-05 / HC-06 vinculado
    if (showDeviceDialog) {
        AlertDialog(
            onDismissRequest = { showDeviceDialog = false },
            containerColor = CardWhite,
            title = { Text("Seleccionar Arduino", fontWeight = FontWeight.Bold, color = TextPrimary) },
            text = {
                if (pairedDevices.isEmpty()) {
                    Text(
                        "No hay dispositivos vinculados. Vincula tu módulo HC-05 o HC-06 desde los ajustes de Bluetooth de Android.",
                        color = TextSecondary
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        pairedDevices.forEach { device ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { connectToDevice(device) },
                                shape = RoundedCornerShape(12.dp),
                                color = BgLight
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(device.name ?: "Dispositivo", fontWeight = FontWeight.SemiBold, color = TextPrimary)
                                    Text(device.address, fontSize = 12.sp, color = TextSecondary)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDeviceDialog = false }) {
                    Text("Cerrar", color = BlueAccent)
                }
            }
        )
    }

    Scaffold(
        containerColor = BgLight,
        bottomBar = {
            BottomNavBar(
                selectedTab = selectedTab,
                onTabSelected = { selectedTab = it }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> InicioScreen(
                    deviceName = connectedDeviceName,
                    isConnected = isConnected,
                    temperatura = temperatura,
                    humedad = humedad,
                    ventiladorOn = estadoVentilador,
                    bombaOn = estadoBomba,
                    onBluetoothClick = { onBluetoothCardClick() }
                )
                1 -> AutomaticoScreen(
                    modoAutomatico = modoAutomatico,
                    tempUmbral = tempUmbral,
                    humedadUmbral = humedadUmbral,
                    onToggleAuto = { active ->
                        modoAutomatico = active
                        if (active) {
                            sendCommand("A")
                        } else {
                            // Fuerza modo manual enviando toggle o estado manual
                            sendCommand("M")
                        }
                    },
                    onTempUmbralChange = { nuevaTemp ->
                        tempUmbral = nuevaTemp
                        sendCommand("T$nuevaTemp\n")
                    },
                    onHumedadUmbralChange = { nuevaHum ->
                        humedadUmbral = nuevaHum
                        sendCommand("H$nuevaHum\n")
                    }
                )
                2 -> ManualScreen(
                    modoAutomatico = modoAutomatico,
                    ventiladorOn = estadoVentilador,
                    bombaOn = estadoBomba,
                    onToggleVentilador = {
                        modoAutomatico = false
                        estadoVentilador = !estadoVentilador
                        sendCommand("V")
                    },
                    onToggleBomba = {
                        modoAutomatico = false
                        estadoBomba = !estadoBomba
                        sendCommand("B")
                    }
                )
            }
        }
    }
}

// ==================== PANTALLA 1: INICIO ====================
@Composable
fun InicioScreen(
    deviceName: String,
    isConnected: Boolean,
    temperatura: String,
    humedad: Int,
    ventiladorOn: Boolean,
    bombaOn: Boolean,
    onBluetoothClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp)
    ) {
        ScreenHeader(
            tag = "PANEL DE CONTROL",
            title = "Control ambiental",
            subtitle = "Gestiona tu Arduino por Bluetooth."
        )

        Spacer(modifier = Modifier.height(20.dp))

        // Tarjeta Azul Marino: Dispositivo Vinculado
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onBluetoothClick() },
            shape = RoundedCornerShape(20.dp),
            color = NavyDark
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "DISPOSITIVO VINCULADO",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = deviceName,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = NavyLight
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(if (isConnected) Color(0xFF60A5FA) else Color(0xFF94A3B8))
                            )
                            Text(
                                text = if (isConnected) "Bluetooth conectado" else "Tocar para conectar",
                                color = Color(0xFFE2E8F0),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(NavyLight),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bluetooth,
                        contentDescription = "Bluetooth",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Encabezado Lecturas actuales
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Lecturas actuales",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            StatusPill(text = "Sensor Arduino", isActive = true)
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Dos tarjetas de sensores lado a lado
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SensorCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Outlined.Thermostat,
                label = "Temperatura",
                value = temperatura,
                unit = "°C"
            )
            SensorCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Outlined.WaterDrop,
                label = "Humedad",
                value = humedad.toString(),
                unit = "%"
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = "Estado de los equipos",
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Tarjeta Estado de los equipos
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = CardWhite,
            border = BorderStroke(1.dp, BorderSubtle)
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                EquipmentStatusRow(
                    icon = Icons.Rounded.Air,
                    name = "Ventilador",
                    statusText = if (ventiladorOn) "Encendido" else "Apagado",
                    isActive = ventiladorOn
                )
                HorizontalDivider(color = BorderSubtle, thickness = 1.dp)
                EquipmentStatusRow(
                    icon = Icons.Outlined.WaterDrop,
                    name = "Bomba de agua",
                    statusText = if (bombaOn) "Encendida" else "Apagada",
                    isActive = bombaOn
                )
            }
        }
    }
}

// ==================== PANTALLA 2: AUTOMÁTICO ====================
@Composable
fun AutomaticoScreen(
    modoAutomatico: Boolean,
    tempUmbral: Int,
    humedadUmbral: Int,
    onToggleAuto: (Boolean) -> Unit,
    onTempUmbralChange: (Int) -> Unit,
    onHumedadUmbralChange: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp)
    ) {
        ScreenHeader(
            tag = "CONTROL AMBIENTAL",
            title = "Automatización",
            subtitle = null
        )

        Spacer(modifier = Modifier.height(20.dp))

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = CardWhite,
            border = BorderStroke(1.dp, Color(0xFF94A3B8))
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Modo automático",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Usa los umbrales para activar los equipos.",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = modoAutomatico,
                        onCheckedChange = onToggleAuto,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = BlueAccent,
                            uncheckedThumbColor = Color.White,
                            uncheckedTrackColor = Color(0xFF94A3B8),
                            uncheckedBorderColor = Color.Transparent
                        )
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                Text(
                    text = "Umbrales de activación",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ThresholdDropdown(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Outlined.Thermostat,
                        title = "Temperatura",
                        subtitle = "Ventilador",
                        selectedValue = tempUmbral,
                        unit = "°C",
                        options = (20..40).toList(),
                        onValueSelected = onTempUmbralChange
                    )

                    ThresholdDropdown(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Outlined.WaterDrop,
                        title = "Humedad",
                        subtitle = "Bomba de agua",
                        selectedValue = humedadUmbral,
                        unit = "%",
                        options = listOf(15, 20, 25, 30, 35, 40, 45, 50, 60, 70),
                        onValueSelected = onHumedadUmbralChange
                    )
                }
            }
        }
    }
}

// ==================== PANTALLA 3: MANUAL ====================
@Composable
fun ManualScreen(
    modoAutomatico: Boolean,
    ventiladorOn: Boolean,
    bombaOn: Boolean,
    onToggleVentilador: () -> Unit,
    onToggleBomba: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp)
    ) {
        ScreenHeader(
            tag = "CONTROL AMBIENTAL",
            title = "Control manual",
            subtitle = "Gestiona el ventilador y la bomba de agua."
        )

        Spacer(modifier = Modifier.height(20.dp))

        // Banner Azul Marino
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = NavyDark
        ) {
            Row(
                modifier = Modifier.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(NavyLight),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column {
                    Text(
                        text = if (!modoAutomatico) "Modo manual activo" else "Modo automático en curso",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (!modoAutomatico)
                            "El modo automático está desactivado."
                        else
                            "Al activar un equipo pasará a modo manual.",
                        color = Color(0xFFCBD5E1),
                        fontSize = 12.sp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = "Equipos",
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )
        Text(
            text = "Enciende o apaga cada equipo por separado.",
            fontSize = 13.sp,
            color = TextSecondary
        )

        Spacer(modifier = Modifier.height(14.dp))

        ManualEquipmentCard(
            icon = Icons.Rounded.Air,
            title = "Ventilador",
            statusText = if (ventiladorOn) "Encendido" else "Apagado",
            isChecked = ventiladorOn,
            onToggle = { onToggleVentilador() }
        )

        Spacer(modifier = Modifier.height(12.dp))

        ManualEquipmentCard(
            icon = Icons.Outlined.WaterDrop,
            title = "Bomba de agua",
            statusText = if (bombaOn) "Encendida" else "Apagada",
            isChecked = bombaOn,
            onToggle = { onToggleBomba() }
        )
    }
}

// ==================== COMPONENTES REUTILIZABLES ====================

@Composable
fun ScreenHeader(tag: String, title: String, subtitle: String?) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .width(8.dp)
                    .height(2.dp)
                    .background(BlueAccent)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = tag,
                color = BlueAccent,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = title,
            fontSize = 28.sp,
            fontWeight = FontWeight.ExtraBold,
            color = TextPrimary
        )
        if (subtitle != null) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 14.sp,
                color = TextSecondary
            )
        }
    }
}

@Composable
fun SensorCard(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    label: String,
    value: String,
    unit: String
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = CardWhite,
        border = BorderStroke(1.dp, BorderSubtle)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(BlueSoftBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = BlueAccent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(text = label, fontSize = 13.sp, color = TextSecondary)
            Spacer(modifier = Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = value,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = unit,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondary,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }
        }
    }
}

@Composable
fun EquipmentStatusRow(
    icon: ImageVector,
    name: String,
    statusText: String,
    isActive: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = name,
                tint = BlueAccent,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = name,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
        }
        StatusPill(text = statusText, isActive = isActive)
    }
}

@Composable
fun StatusPill(text: String, isActive: Boolean) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (isActive) BlueSoftBg else PillInactiveBg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(if (isActive) BlueAccent else TextSecondary)
            )
            Text(
                text = text,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (isActive) BlueAccent else TextSecondary
            )
        }
    }
}

@Composable
fun ThresholdDropdown(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    title: String,
    subtitle: String,
    selectedValue: Int,
    unit: String,
    options: List<Int>,
    onValueSelected: (Int) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = BlueAccent,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(text = title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
        }
        Text(
            text = subtitle,
            fontSize = 11.sp,
            color = TextSecondary,
            modifier = Modifier.padding(start = 19.dp)
        )
        Spacer(modifier = Modifier.height(8.dp))

        Box {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, BorderSubtle, RoundedCornerShape(12.dp))
                    .clickable { expanded = true }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "$selectedValue",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = unit,
                        fontSize = 12.sp,
                        color = TextSecondary,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Seleccionar",
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }

            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                containerColor = CardWhite
            ) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text("$option $unit", color = TextPrimary) },
                        onClick = {
                            onValueSelected(option)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun ManualEquipmentCard(
    icon: ImageVector,
    title: String,
    statusText: String,
    isChecked: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = CardWhite,
        border = BorderStroke(1.dp, BorderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(BlueSoftBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = BlueAccent,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column {
                    Text(
                        text = title,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = statusText,
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                }
            }

            Switch(
                checked = isChecked,
                onCheckedChange = { onToggle() },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = BlueAccent,
                    uncheckedThumbColor = Color.White,
                    uncheckedTrackColor = Color(0xFF94A3B8),
                    uncheckedBorderColor = Color.Transparent
                )
            )
        }
    }
}

@Composable
fun BottomNavBar(selectedTab: Int, onTabSelected: (Int) -> Unit) {
    val items = listOf(
        Pair("Inicio", Icons.Outlined.Home),
        Pair("Automático", Icons.Outlined.Bolt),
        Pair("Manual", Icons.Outlined.Tune)
    )

    Surface(
        color = CardWhite,
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            items.forEachIndexed { index, item ->
                val isSelected = selectedTab == index
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isSelected) BlueSoftBg else Color.Transparent)
                        .clickable { onTabSelected(index) }
                        .padding(horizontal = 22.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = item.second,
                        contentDescription = item.first,
                        tint = if (isSelected) BlueAccent else TextSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = item.first,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) BlueAccent else TextSecondary
                    )
                }
            }
        }
    }
}
