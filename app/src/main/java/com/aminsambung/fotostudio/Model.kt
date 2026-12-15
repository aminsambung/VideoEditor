package com.aminsambung.fotostudio

data class AdjustDef(
    val key: String,
    val label: String,
    val min: Float = -100f,
    val video: Boolean = true
)

object Adjusts {
    val all = listOf(
        AdjustDef("exposure", "Pencahayaan"),
        AdjustDef("brilliance", "Kecemerlangan", video = false),
        AdjustDef("highlights", "Sorotan", video = false),
        AdjustDef("shadows", "Bayangan", video = false),
        AdjustDef("brightness", "Kecerahan"),
        AdjustDef("contrast", "Kontras"),
        AdjustDef("blackpoint", "Titik Hitam", video = false),
        AdjustDef("saturation", "Saturasi"),
        AdjustDef("vibrance", "Vibrance", video = false),
        AdjustDef("warmth", "Kehangatan"),
        AdjustDef("tint", "Rona"),
        AdjustDef("sharpness", "Ketajaman", video = false),
        AdjustDef("definition", "Definisi", video = false),
        AdjustDef("noise", "Pengurangan Gangguan", min = 0f, video = false),
        AdjustDef("vignette", "Vinyet", video = false)
    )
    val video = all.filter { it.video }
}

data class FilterDef(
    val id: String,
    val label: String,
    val sat: Float = 0f,
    val contrast: Float = 0f,
    val warmth: Float = 0f,
    val tint: Float = 0f,
    val brightness: Float = 0f,
    val gray: Boolean = false,
    val fade: Float = 0f
)

object Filters {
    val all = listOf(
        FilterDef("none", "Asli"),
        FilterDef("vivid", "Vivid", sat = 0.30f, contrast = 0.10f),
        FilterDef("vivid_warm", "Vivid Hangat", sat = 0.30f, contrast = 0.10f, warmth = 0.30f),
        FilterDef("vivid_cool", "Vivid Dingin", sat = 0.30f, contrast = 0.10f, warmth = -0.30f),
        FilterDef("dramatic", "Dramatis", sat = -0.15f, contrast = 0.35f, brightness = -0.05f),
        FilterDef("dramatic_warm", "Dramatis Hangat", sat = -0.10f, contrast = 0.35f, brightness = -0.05f, warmth = 0.30f),
        FilterDef("dramatic_cool", "Dramatis Dingin", sat = -0.10f, contrast = 0.35f, brightness = -0.05f, warmth = -0.30f),
        FilterDef("mono", "Mono", contrast = 0.05f, gray = true),
        FilterDef("silvertone", "Silvertone", contrast = 0.10f, gray = true, fade = 0.15f, warmth = -0.05f),
        FilterDef("noir", "Noir", contrast = 0.50f, brightness = -0.08f, gray = true)
    )

    fun byId(id: String): FilterDef = all.firstOrNull { it.id == id } ?: all[0]
}

data class AspectDef(val id: String, val label: String, val ratio: Float?)

object Aspects {
    val all = listOf(
        AspectDef("free", "Asli", null),
        AspectDef("1:1", "Persegi", 1f),
        AspectDef("4:3", "4:3", 4f / 3f),
        AspectDef("3:4", "3:4", 3f / 4f),
        AspectDef("3:2", "3:2", 3f / 2f),
        AspectDef("2:3", "2:3", 2f / 3f),
        AspectDef("16:9", "16:9", 16f / 9f),
        AspectDef("9:16", "9:16", 9f / 16f)
    )

    fun ratio(id: String): Float? = all.firstOrNull { it.id == id }?.ratio
}

data class Recipe(val label: String, val values: Map<String, Float>, val filterId: String = "none")

object Recipes {
    val all = listOf(
        Recipe(
            "Nuansa Lembut",
            mapOf(
                "exposure" to 10f, "brilliance" to 20f, "highlights" to 5f, "shadows" to 10f,
                "brightness" to -15f, "contrast" to 10f, "warmth" to 5f, "saturation" to -6f,
                "sharpness" to 20f, "noise" to 5f
            )
        ),
        Recipe(
            "Hangat Dramatis",
            mapOf(
                "exposure" to 8f, "brilliance" to -10f, "highlights" to -15f,
                "shadows" to -10f, "warmth" to 25f, "contrast" to 10f
            ),
            "dramatic_warm"
        ),
        Recipe(
            "Segar Cerah",
            mapOf(
                "exposure" to 10f, "brightness" to 10f, "shadows" to 20f,
                "vibrance" to 25f, "saturation" to 10f, "sharpness" to 15f
            )
        ),
        Recipe(
            "Sinematik",
            mapOf(
                "contrast" to 25f, "shadows" to -10f, "warmth" to -10f,
                "saturation" to 10f, "vignette" to 20f
            )
        )
    )
}

data class EditState(
    val adjust: Map<String, Float> = emptyMap(),
    val filterId: String = "none",
    val filterIntensity: Float = 100f,
    val rotation: Int = 0,
    val flipH: Boolean = false,
    val straighten: Float = 0f,
    val aspect: String = "free",
    val zoom: Float = 1f
) {
    fun a(key: String): Float = adjust[key] ?: 0f
    fun setAdj(key: String, v: Float): EditState = copy(adjust = adjust + (key to v))
}

/** Papan klip untuk "Salin Edit" / "Tempel Edit". */
object EditClipboard {
    var adjust: Map<String, Float>? = null
    var filterId: String = "none"
    var filterIntensity: Float = 100f
}
