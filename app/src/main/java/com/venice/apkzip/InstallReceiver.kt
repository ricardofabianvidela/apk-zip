package com.venice.apkzip

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.widget.Toast
import java.io.File

object Cola {
    private var items: List<Pair<String, List<File>>> = emptyList()
    private var indice = 0
    var ok = 0
    var fallos = 0

    fun cargar(nuevos: List<Pair<String, List<File>>>) {
        items = nuevos
        indice = 0
        ok = 0
        fallos = 0
    }

    fun actual(): Pair<String, List<File>>? = items.getOrNull(indice)

    fun avanzar() {
        indice++
    }
}

class InstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmacion = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirmacion != null) {
                    confirmacion.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(confirmacion)
                } else {
                    seguir(context)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                Cola.ok++
                seguir(context)
            }
            else -> {
                Cola.fallos++
                seguir(context)
            }
        }
    }

    private fun seguir(context: Context) {
        Cola.avanzar()
        Instalador.continuar(context)
    }
}

object Instalador {

    fun continuar(context: Context) {
        val actual = Cola.actual()
        if (actual == null) {
            Toast.makeText(
                context,
                "Terminado: ${Cola.ok} instaladas, ${Cola.fallos} fallidas",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val (pkg, archivos) = actual
        try {
            val instalador = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL
            )
            params.setAppPackageName(pkg)
            val id = instalador.createSession(params)

            instalador.openSession(id).use { sesion ->
                archivos.forEach { archivo ->
                    sesion.openWrite(archivo.name, 0L, archivo.length()).use { salida ->
                        archivo.inputStream().use { it.copyTo(salida) }
                    }
                }
                val intent = Intent(context, InstallReceiver::class.java)
                    .setPackage(context.packageName)
                val pendiente = android.app.PendingIntent.getBroadcast(
                    context,
                    id,
                    intent,
                    android.app.PendingIntent.FLAG_MUTABLE or
                        android.app.PendingIntent.FLAG_UPDATE_CURRENT
                )
                sesion.commit(pendiente.intentSender)
            }
        } catch (e: Exception) {
            Cola.fallos++
            Cola.avanzar()
            continuar(context)
        }
    }
}
