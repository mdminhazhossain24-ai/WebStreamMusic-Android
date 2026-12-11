package com.example.webstreammusic

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class WebTrack(
    val title: String,
    val subtitle: String,
    val streamUrl: String,
    val artworkUrl: String? = null,
    val isRadio: Boolean = false
)

enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
    AMOLED("AMOLED Black")
}

enum class AccentPalette(val label: String, val colorHex: Long) {
    DYNAMIC("Material You", 0L),
    OCEAN("Ocean Blue", 0xFF38BDF8),
    VIOLET("Neon Violet", 0xFFA855F7),
    EMERALD("Emerald", 0xFF10B981),
    CORAL("Sunset Coral", 0xFFFB7185),
    AMBER("Gold Amber", 0xFFF59E0B)
}

enum class ArtworkShape(val label: String) {
    ROUNDED("Rounded"),
    CIRCLE("Circle"),
    SQUARE("Sharp")
}

data class AppCustomization(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val accentPalette: AccentPalette = AccentPalette.DYNAMIC,
    val artworkShape: ArtworkShape = ArtworkShape.ROUNDED,
    val compactList: Boolean = false
)

object PlayerBridge {
    val crossfadeSeconds = MutableStateFlow(4)
    val autoMixEnabled = MutableStateFlow(true)
    val eqEnabled = MutableStateFlow(false)
    val eqFreqLabels = MutableStateFlow<List<String>>(emptyList())
    val eqBandLevels = MutableStateFlow<List<Int>>(emptyList())
    val eqMinLevel = MutableStateFlow(-1500)
    val eqMaxLevel = MutableStateFlow(1500)
    val eqPresets = MutableStateFlow<List<String>>(emptyList())
    val eqPresetIndex = MutableStateFlow(-1)
    val bassBoostStrength = MutableStateFlow(0)
    val sleepTimerEndMs = MutableStateFlow(0L)
    val isCrossfading = MutableStateFlow(false)

    var onEqToggled: ((Boolean) -> Unit)? = null
    var onBandChanged: ((Int, Int) -> Unit)? = null
    var onBassChanged: ((Int) -> Unit)? = null
    var onPresetSelected: ((Int) -> Unit)? = null

    fun saveAudioSettings(context: Context) {
        context.getSharedPreferences("ws_prefs", Context.MODE_PRIVATE).edit()
            .putInt("crossfade_sec", crossfadeSeconds.value)
            .putBoolean("automix", autoMixEnabled.value)
            .putBoolean("eq_enabled", eqEnabled.value)
            .putInt("bass_boost", bassBoostStrength.value)
            .apply()
    }

    fun loadAudioSettings(context: Context) {
        val prefs = context.getSharedPreferences("ws_prefs", Context.MODE_PRIVATE)
        crossfadeSeconds.value = prefs.getInt("crossfade_sec", 4)
        autoMixEnabled.value = prefs.getBoolean("automix", true)
        eqEnabled.value = prefs.getBoolean("eq_enabled", false)
        bassBoostStrength.value = prefs.getInt("bass_boost", 0)
    }

    fun saveCustomization(context: Context, custom: AppCustomization) {
        context.getSharedPreferences("ws_prefs", Context.MODE_PRIVATE).edit()
            .putString("theme_mode", custom.themeMode.name)
            .putString("accent", custom.accentPalette.name)
            .putString("art_shape", custom.artworkShape.name)
            .putBoolean("compact_list", custom.compactList)
            .apply()
    }

    fun loadCustomization(context: Context): AppCustomization {
        val prefs = context.getSharedPreferences("ws_prefs", Context.MODE_PRIVATE)
        return AppCustomization(
            themeMode = runCatching {
                AppThemeMode.valueOf(prefs.getString("theme_mode", AppThemeMode.SYSTEM.name)!!)
            }.getOrDefault(AppThemeMode.SYSTEM),
            accentPalette = runCatching {
                AccentPalette.valueOf(prefs.getString("accent", AccentPalette.DYNAMIC.name)!!)
            }.getOrDefault(AccentPalette.DYNAMIC),
            artworkShape = runCatching {
                ArtworkShape.valueOf(prefs.getString("art_shape", ArtworkShape.ROUNDED.name)!!)
            }.getOrDefault(ArtworkShape.ROUNDED),
            compactList = prefs.getBoolean("compact_list", false)
        )
    }

    fun saveFavorites(context: Context, list: List<WebTrack>) {
        val array = JSONArray()
        list.forEach { t ->
            array.put(JSONObject().apply {
                put("title", t.title)
                put("subtitle", t.subtitle)
                put("streamUrl", t.streamUrl)
                put("artworkUrl", t.artworkUrl ?: "")
                put("isRadio", t.isRadio)
            })
        }
        context.getSharedPreferences("ws_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("favorites", array.toString())
            .apply()
    }

    fun loadFavorites(context: Context): List<WebTrack> {
        val raw = context.getSharedPreferences("ws_prefs", Context.MODE_PRIVATE)
            .getString("favorites", null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            List(array.length()) { i ->
                val obj = array.getJSONObject(i)
                WebTrack(
                    title = obj.optString("title", "Saved Track"),
                    subtitle = obj.optString("subtitle", ""),
                    streamUrl = obj.optString("streamUrl", ""),
                    artworkUrl = obj.optString("artworkUrl").ifBlank { null },
                    isRadio = obj.optBoolean("isRadio", false)
                )
            }.filter { it.streamUrl.isNotBlank() }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
