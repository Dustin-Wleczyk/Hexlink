package jempasam.hexlink.spirit

internal object ColorSpirit {
    private val names = listOf(
        "Black", "Dark Blue", "Blue", "Dark green", "Dark Cyan", "Sky Blue", "Green", "Mint", "Cyan",
        "Dark Red", "Purple", "Lavender", "Kaki", "Black", "Black", "Lime", "Pale Lime", "Light Blue",
        "Red", "Fuschia", "Magenta", "Orange", "Tulip", "Fuschia Pink", "Yellow", "Light Yellow", "White",
    )

    fun name(rgb: Int): String = names[(rgb shr 16 and 255) / 86 * 9 + (rgb shr 8 and 255) / 86 * 3 + (rgb and 255) / 86]

    fun mix(first: Int, second: Int): Int {
        val red = ((first shr 16 and 255) + (second shr 16 and 255)) / 2
        val green = ((first shr 8 and 255) + (second shr 8 and 255)) / 2
        val blue = ((first and 255) + (second and 255)) / 2
        return (red shl 16) or (green shl 8) or blue
    }
}
