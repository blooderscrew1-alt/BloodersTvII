package com.example.data.model

/**
 * How the player should handle content whose aspect ratio does not match the
 * screen. AUTO only changes the picture when bars are actually likely, so a
 * 16:9 channel on a 16:9 screen keeps its original geometry.
 */
enum class VideoFitMode(
    val id: String,
    val label: String,
    val description: String
) {
    AUTO(
        id = "auto",
        label = "Auto",
        description = "Detecta el video y elimina las barras negras."
    ),
    FIT(
        id = "fit",
        label = "Ajustar",
        description = "Muestra el video completo; pueden quedar barras."
    ),
    STRETCH(
        id = "stretch",
        label = "Estirar",
        description = "Llena la pantalla con el video completo, sin recortar."
    ),
    CROP(
        id = "crop",
        label = "Rellenar",
        description = "Llena la pantalla recortando los bordes del video."
    ),
    OFF(
        id = "off",
        label = "Desactivado",
        description = "No modifica el tamaño ni la relación del video."
    );

    val isActive: Boolean
        get() = this != OFF && this != FIT

    companion object {
        fun fromId(id: String?): VideoFitMode =
            entries.firstOrNull { it.id == id } ?: AUTO
    }
}
