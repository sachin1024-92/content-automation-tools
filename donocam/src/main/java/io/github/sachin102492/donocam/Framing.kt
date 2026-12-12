package io.github.sachin102492.donocam

import java.util.Locale

/** Sizing and naming rules for the two videos. No Android classes, so it can be unit-tested. */
object Framing {
    /** Where both videos are saved, under the phone's shared storage. */
    const val FOLDER = "Movies/DonoCam"

    /** Height of a 16:9 frame for a given width. */
    private const val NINE_SIXTEENTHS = 9f / 16f

    data class Size(val width: Int, val height: Int) {
        val isLandscape: Boolean get() = width >= height
    }

    /** The size a video is shown at: width and height swap when it is stored rotated by 90 or 270 degrees. */
    fun displayed(storedWidth: Int, storedHeight: Int, rotationDegrees: Int): Size =
        if (rotationDegrees % 180 != 0) Size(storedHeight, storedWidth) else Size(storedWidth, storedHeight)

    /**
     * Size of the second video: the centre of [take] cut to the other shape. An upright take gives a
     * 16:9 cut across its full width; a sideways take gives a 9:16 cut across its full height.
     * Encoders need even sides, and a cut larger than Full HD is scaled down to Full HD.
     */
    fun secondCut(take: Size): Size {
        val cut = if (take.isLandscape) {
            Size((take.height * NINE_SIXTEENTHS).toInt(), take.height)
        } else {
            Size(take.width, (take.width * NINE_SIXTEENTHS).toInt())
        }
        val shortSide = minOf(cut.width, cut.height)
        val sized = when {
            shortSide <= 1080 -> cut
            cut.isLandscape -> Size(1920, 1080)
            else -> Size(1080, 1920)
        }
        return Size(even(sized.width), even(sized.height))
    }

    private fun even(value: Int): Int = maxOf(2, value - value % 2)

    /**
     * The part of the upright preview frame that both videos keep: its full width and a centred
     * band as tall as width x 9/16. Returns the band's top and bottom, measured from the frame's top.
     */
    fun sharedBand(frameWidth: Float, frameHeight: Float): Pair<Float, Float> {
        val bandHeight = minOf(frameHeight, frameWidth * NINE_SIXTEENTHS)
        val top = (frameHeight - bandHeight) / 2f
        return top to top + bandHeight
    }

    fun shapeName(isLandscape: Boolean): String = if (isLandscape) "landscape" else "portrait"

    fun fileName(takeName: String, isLandscape: Boolean): String = "${takeName}_${shapeName(isLandscape)}.mp4"

    /** 75 seconds reads as 1:15. */
    fun clock(seconds: Long): String = String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60)
}
