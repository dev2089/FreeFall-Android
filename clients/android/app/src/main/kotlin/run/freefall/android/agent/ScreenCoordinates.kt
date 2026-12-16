package run.freefall.android.agent

object ScreenCoordinates {
    fun toDisplay(
        x: Float,
        y: Float,
        imageWidth: Int,
        imageHeight: Int,
        displayWidth: Int,
        displayHeight: Int,
    ): Pair<Float, Float> {
        require(imageWidth > 0 && imageHeight > 0 && displayWidth > 0 && displayHeight > 0)
        return (x * displayWidth / imageWidth).coerceIn(0f, (displayWidth - 1).toFloat()) to
            (y * displayHeight / imageHeight).coerceIn(0f, (displayHeight - 1).toFloat())
    }

    fun boundsInImage(bounds: IntArray, imageWidth: Int, imageHeight: Int, displayWidth: Int, displayHeight: Int): List<Int> {
        require(bounds.size == 4 && imageWidth > 0 && imageHeight > 0 && displayWidth > 0 && displayHeight > 0)
        val scaleX = imageWidth.toFloat() / displayWidth
        val scaleY = imageHeight.toFloat() / displayHeight
        return listOf(
            (bounds[0] * scaleX).toInt(),
            (bounds[1] * scaleY).toInt(),
            (bounds[2] * scaleX).toInt(),
            (bounds[3] * scaleY).toInt(),
        )
    }
}
