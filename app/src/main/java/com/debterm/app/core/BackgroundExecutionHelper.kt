package com.debterm.app.core

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * Multi-manufacturer background execution advisor & deep-link launcher.
 * Handles aggressive OEM battery/process killers (Huawei EMUI, Honor MagicOS, Xiaomi MIUI/HyperOS,
 * Samsung One UI, OPPO ColorOS, Realme UI, OnePlus OxygenOS, Vivo FuntouchOS/OriginOS,
 * Tecno/Infinix HiOS/XOS, Asus ZenUI, Motorola, and AOSP/Pixel).
 */
object BackgroundExecutionHelper {

    enum class OemFamily(val displayName: String) {
        HUAWEI_HONOR("Huawei / Honor (EMUI / MagicOS)"),
        XIAOMI("Xiaomi / Redmi / POCO (MIUI / HyperOS)"),
        SAMSUNG("Samsung (One UI)"),
        OPPO_REALME_ONEPLUS("OPPO / Realme / OnePlus (ColorOS / OxygenOS)"),
        VIVO("Vivo / iQOO (FuntouchOS / OriginOS)"),
        TRANSSION("Tecno / Infinix / Itel (HiOS / XOS)"),
        ASUS("ASUS (ZenUI / ROG UI)"),
        MOTOROLA("Motorola / Lenovo"),
        GENERIC_ANDROID("Android Estándar / Pixel")
    }

    data class OemGuide(
        val family: OemFamily,
        val headline: String,
        val requiresManualOemSteps: Boolean,
        val steps: List<String>,
        val extraTip: String,
        val primaryButtonLabel: String,
        val deepLinkIntents: List<Pair<String, String>> // (packageName, className)
    )

    fun detectOem(
        manufacturer: String = Build.MANUFACTURER ?: "",
        brand: String = Build.BRAND ?: ""
    ): OemFamily {
        val m = "$manufacturer $brand".lowercase()
        return when {
            m.contains("huawei") || m.contains("honor") -> OemFamily.HUAWEI_HONOR
            m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") -> OemFamily.XIAOMI
            m.contains("samsung") -> OemFamily.SAMSUNG
            m.contains("oppo") || m.contains("realme") || m.contains("oneplus") -> OemFamily.OPPO_REALME_ONEPLUS
            m.contains("vivo") || m.contains("iqoo") -> OemFamily.VIVO
            m.contains("tecno") || m.contains("infinix") || m.contains("itel") -> OemFamily.TRANSSION
            m.contains("asus") -> OemFamily.ASUS
            m.contains("motorola") || m.contains("lenovo") -> OemFamily.MOTOROLA
            else -> OemFamily.GENERIC_ANDROID
        }
    }

    fun getGuide(family: OemFamily = detectOem()): OemGuide {
        return when (family) {
            OemFamily.HUAWEI_HONOR -> OemGuide(
                family = family,
                headline = "Configuración obligatoria en Huawei / Honor",
                requiresManualOemSteps = true,
                steps = listOf(
                    "1. Entra a Ajustes → Batería → Inicio de aplicaciones (o pulsa el botón de abajo).",
                    "2. Busca KerneX Debian y DESACTIVA «Gestión automática».",
                    "3. En el menú de gestión manual deja:\n   • Inicio automático: OFF (desactivado)\n   • Inicio secundario: OFF (desactivado)\n   • Ejecutar en segundo plano: ON (activado) ✅",
                    "4. Pulsa Aceptar y también desactiva la optimización de batería del sistema."
                ),
                extraTip = "Sin desactivar «Gestión automática», EMUI / MagicOS cierra los procesos Debian, servidores y agentes de IA al apagar la pantalla.",
                primaryButtonLabel = "Abrir Inicio de aplicaciones",
                deepLinkIntents = listOf(
                    "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
                    "com.hihonor.systemmanager" to "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
                    "com.huawei.systemmanager" to "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity",
                    "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity"
                )
            )
            OemFamily.XIAOMI -> OemGuide(
                family = family,
                headline = "Configuración recomendada en Xiaomi / Redmi / POCO",
                requiresManualOemSteps = true,
                steps = listOf(
                    "1. Entra a Ajustes → Aplicaciones → Administrar aplicaciones → KerneX Debian.",
                    "2. Toca «Ahorro de batería» y selecciona «Sin restricciones».",
                    "3. Activa «Inicio automático en segundo plano» (opcional si usas servicios persistentes).",
                    "4. En la vista de Apps Recientes, mantén presionada la tarjeta de KerneX Debian y toca el candado 🔒."
                ),
                extraTip = "MIUI / HyperOS cierra procesos PRoot en segundo plano si el ahorro de batería queda en modo «Ahorro MIUI».",
                primaryButtonLabel = "Abrir Ajustes MIUI / HyperOS",
                deepLinkIntents = listOf(
                    "com.miui.powerkeeper" to "com.miui.powerkeeper.ui.HiddenAppsConfigActivity",
                    "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )
            )
            OemFamily.SAMSUNG -> OemGuide(
                family = family,
                headline = "Configuración recomendada en Samsung One UI",
                requiresManualOemSteps = true,
                steps = listOf(
                    "1. Entra a Ajustes → Aplicaciones → KerneX Debian → Batería.",
                    "2. Selecciona «Sin restricciones».",
                    "3. Ve a Cuidado del dispositivo → Batería → Límites de uso en segundo plano.",
                    "4. Entra a «Aplicaciones nunca inactivas» y añade KerneX Debian."
                ),
                extraTip = "One UI suspende automáticamente sesiones SSH, servidores locales y descargas largas si la app no está en «Sin restricciones».",
                primaryButtonLabel = "Abrir Cuidado de Batería Samsung",
                deepLinkIntents = listOf(
                    "com.samsung.android.lool" to "com.samsung.android.sm.battery.ui.BatteryActivity",
                    "com.samsung.android.sm" to "com.samsung.android.sm.battery.ui.BatteryActivity"
                )
            )
            OemFamily.OPPO_REALME_ONEPLUS -> OemGuide(
                family = family,
                headline = "Configuración recomendada en OPPO / Realme / OnePlus",
                requiresManualOemSteps = true,
                steps = listOf(
                    "1. Entra a Ajustes → Aplicaciones → KerneX Debian → Uso de batería.",
                    "2. Activa «Permitir actividad en segundo plano».",
                    "3. Desactiva «Optimizar uso de batería» / elige «No optimizar».",
                    "4. En Apps Recientes bloquea KerneX Debian con el candado 🔒."
                ),
                extraTip = "ColorOS / OxygenOS / Realme UI detiene procesos en segundo plano tras pocos minutos con la pantalla apagada.",
                primaryButtonLabel = "Abrir Gestor de Batería",
                deepLinkIntents = listOf(
                    "com.oplus.battery" to "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity",
                    "com.coloros.safecenter" to "com.coloros.safecenter.startupapp.StartupAppListActivity",
                    "com.oneplus.security" to "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"
                )
            )
            OemFamily.VIVO -> OemGuide(
                family = family,
                headline = "Configuración recomendada en Vivo / iQOO",
                requiresManualOemSteps = true,
                steps = listOf(
                    "1. Entra a Ajustes → Batería → Consumo de energía en segundo plano.",
                    "2. Selecciona KerneX Debian y activa «Consumo alto en segundo plano».",
                    "3. En Ajustes → Aplicaciones → KerneX Debian → Batería elige «Sin restricciones»."
                ),
                extraTip = "FuntouchOS / OriginOS limita procesos en segundo plano de forma agresiva cuando cambias de app.",
                primaryButtonLabel = "Abrir Ajustes Vivo / iQOO",
                deepLinkIntents = listOf(
                    "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
                    "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"
                )
            )
            OemFamily.TRANSSION -> OemGuide(
                family = family,
                headline = "Configuración recomendada en Tecno / Infinix / Itel",
                requiresManualOemSteps = true,
                steps = listOf(
                    "1. Abre Phone Master → Gestión de inicio automático / Batería.",
                    "2. Desactiva la restricción de fondo para KerneX Debian.",
                    "3. En Ajustes → Aplicaciones → KerneX Debian → Batería selecciona «Sin restricciones»."
                ),
                extraTip = "HiOS / XOS detiene servidores y agentes en segundo plano si no se excluye de Phone Master.",
                primaryButtonLabel = "Abrir Phone Master / Batería",
                deepLinkIntents = listOf(
                    "com.transsion.phonemaster" to "com.cyin.himgr.autostart.AutoStartActivity"
                )
            )
            OemFamily.ASUS -> OemGuide(
                family = family,
                headline = "Configuración recomendada en ASUS ZenUI / ROG",
                requiresManualOemSteps = true,
                steps = listOf(
                    "1. Abre Administrador Móvil → Permisos → Administrador de inicio automático.",
                    "2. Permite KerneX Debian en segundo plano.",
                    "3. En Ajustes → Aplicaciones → KerneX Debian → Batería selecciona «Sin restricciones»."
                ),
                extraTip = "ZenUI / PowerMaster restringe procesos Linux en segundo plano si no está excluido.",
                primaryButtonLabel = "Abrir Administrador ASUS",
                deepLinkIntents = listOf(
                    "com.asus.mobilemanager" to "com.asus.mobilemanager.autostart.AutoStartActivity",
                    "com.asus.mobilemanager" to "com.asus.mobilemanager.powersaver.PowerSaverSettings"
                )
            )
            OemFamily.MOTOROLA -> OemGuide(
                family = family,
                headline = "Configuración recomendada en Motorola / Lenovo",
                requiresManualOemSteps = true,
                steps = listOf(
                    "1. Entra a Ajustes → Aplicaciones → KerneX Debian → Batería.",
                    "2. Selecciona «Sin restricciones».",
                    "3. Si existe «Batería adaptable», asegúrate de que no restrinja KerneX Debian."
                ),
                extraTip = "Con «Sin restricciones» y el WakeLock de KerneX Debian tus sesiones Debian se mantendrán vivas al cambiar de app.",
                primaryButtonLabel = "Abrir Ajustes de Aplicación",
                deepLinkIntents = emptyList()
            )
            OemFamily.GENERIC_ANDROID -> OemGuide(
                family = family,
                headline = "Mantener Debian activo en segundo plano",
                requiresManualOemSteps = false,
                steps = listOf(
                    "1. Pulsa «Desactivar optimización de batería» abajo y acepta el diálogo.",
                    "2. Permite las notificaciones de KerneX Debian para que el servicio persistente mantenga vivas tus sesiones.",
                    "3. En Android 12–15, si ejecutas muchos subprocesos (ej. compilaciones grandes o varios agentes IA), activa «Desactivar restricciones de procesos secundarios» en Opciones de desarrollador."
                ),
                extraTip = "KerneX Debian mantiene un servicio en primer plano + WakeLock/WifiLock para evitar cortes cuando minimizas la app.",
                primaryButtonLabel = "Abrir Ajustes de Batería",
                deepLinkIntents = emptyList()
            )
        }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        return try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
        } catch (_: Throwable) {
            true
        }
    }

    @SuppressLint("BatteryLife")
    fun requestIgnoreBatteryOptimizations(context: Context): Boolean {
        return try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Throwable) {
            openAppBatterySettings(context)
        }
    }

    fun openOemBackgroundSettings(context: Context, guide: OemGuide = getGuide()): Boolean {
        val pm = context.packageManager
        for ((pkg, cls) in guide.deepLinkIntents) {
            try {
                val intent = Intent().apply {
                    component = ComponentName(pkg, cls)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (pm.resolveActivity(intent, 0) != null) {
                    context.startActivity(intent)
                    return true
                }
            } catch (_: Throwable) {}
        }
        return openAppBatterySettings(context)
    }

    fun openAppBatterySettings(context: Context): Boolean {
        return try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Throwable) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
                true
            } catch (_: Throwable) {
                false
            }
        }
    }
}
