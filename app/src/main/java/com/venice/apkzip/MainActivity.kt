package com.venice.apkzip

import android.content.ContentValues
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class AppItem(
    val label: String,
    val packageName: String,
    val icon: Bitmap?,
    val files: List<String>
)

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    Pantalla()
                }
            }
        }
    }

    private suspend fun loadApps(): List<AppItem> = withContext(Dispatchers.IO) {
        val pm = packageManager
        pm.getInstalledApplications(PackageManager.GET_META_DATA)
            .asSequence()
            .filter { it.packageName != packageName }
            .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
            .filter { pm.getLaunchIntentForPackage(it.packageName) != null }
            .map { ai ->
                AppItem(
                    label = pm.getApplicationLabel(ai).toString(),
                    packageName = ai.packageName,
                    icon = iconOf(ai),
                    files = listOfNotNull(ai.sourceDir) + (ai.splitSourceDirs?.toList() ?: emptyList())
                )
            }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    private fun iconOf(ai: ApplicationInfo): Bitmap? = runCatching {
        val d = packageManager.getApplicationIcon(ai)
        if (d is BitmapDrawable) d.bitmap else {
            val bmp = Bitmap.createBitmap(
                d.intrinsicWidth.coerceAtLeast(1),
                d.intrinsicHeight.coerceAtLeast(1),
                Bitmap.Config.ARGB_8888
            )
            val c = Canvas(bmp)
            d.setBounds(0, 0, bmp.width, bmp.height)
            d.draw(c)
            bmp
        }
    }.getOrNull()

    private suspend fun export(selected: List<AppItem>): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, "APKs_$stamp.zip")
                put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                put(MediaStore.Downloads.RELATIVE_PATH, "Download/APKBackup")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return@runCatching null

            contentResolver.openOutputStream(uri)?.use { os ->
                ZipOutputStream(os).use { zip ->
                    zip.putNextEntry(ZipEntry("manifest.txt"))
                    zip.write(
                        selected.joinToString("\n") { "${it.label}\t${it.packageName}" }
                            .toByteArray()
                    )
                    zip.closeEntry()

                    for (app in selected) {
                        for (path in app.files) {
                            val f = File(path)
                            if (!f.exists()) continue
                            zip.putNextEntry(ZipEntry("${app.packageName}/${f.name}"))
                            FileInputStream(f).use { it.copyTo(zip) }
                            zip.closeEntry()
                        }
                    }
                }
            }

            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            contentResolver.update(uri, values, null, null)
            uri
        }.getOrNull()
    }

    @Composable
    private fun Pantalla() {
        var apps by remember { mutableStateOf<List<AppItem>>(emptyList()) }
        var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
        var loading by remember { mutableStateOf(true) }
        var working by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            apps = loadApps()
            loading = false
        }

        Column(Modifier.fillMaxSize()) {
            Text(
                "APK Zip",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(16.dp)
            )

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(onClick = {
                    selected = if (selected.size == apps.size) emptySet()
                    else apps.map { it.packageName }.toSet()
                }) {
                    Text(if (selected.size == apps.size) "Quitar todo" else "Todo")
                }
                Text("${selected.size} de ${apps.size}", Modifier.align(Alignment.CenterVertically))
            }

            if (loading) {
                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator()
                }
            } else {
                LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    items(apps, key = { it.packageName }) { app ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    selected = if (app.packageName in selected)
                                        selected - app.packageName
                                    else selected + app.packageName
                                }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = app.packageName in selected,
                                onCheckedChange = { checked ->
                                    selected = if (checked) selected + app.packageName
                                    else selected - app.packageName
                                }
                            )
                            app.icon?.let {
                                Image(
                                    it.asImageBitmap(), null,
                                    Modifier.size(36.dp).padding(end = 12.dp)
                                )
                            }
                            Column {
                                Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    app.packageName,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        val elegidas = apps.filter { it.packageName in selected }
                        working = true
                        lifecycleScope.launch {
                            val uri = export(elegidas)
                            working = false
                            Toast.makeText(
                                this@MainActivity,
                                if (uri != null) "Guardado en Descargas/APKBackup"
                                else "No se pudo crear el ZIP",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    },
                    enabled = selected.isNotEmpty() && !working,
                    modifier = Modifier.fillMaxWidth().padding(16.dp)
                ) {
                    Text(
                        if (working) "Empaquetando..."
                        else "Exportar ZIP (${selected.size})"
                    )
                }
            }
        }
    }
}
