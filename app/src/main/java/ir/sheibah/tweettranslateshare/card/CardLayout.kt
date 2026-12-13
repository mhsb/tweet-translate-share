package ir.sheibah.tweettranslateshare.card

import android.graphics.Color

/**
 * Every size and color of the tweet card lives here. The design is expected to be tuned by
 * trial and error, so change values here (and only here) when adjusting the look.
 * Dimensions are in pixels of the output PNG (the card is about 1080 px wide).
 */
object CardLayout {
    const val WIDTH = 1080
    const val PADDING = 64f
    /** Above this height the image is scaled down to keep memory use reasonable. */
    const val MAX_HEIGHT = 12000f

    const val AVATAR_SIZE = 120f
    const val HEADER_TEXT_GAP = 28f
    const val NAME_SIZE = 44f
    const val HANDLE_SIZE = 34f
    const val DATE_SIZE = 30f
    const val BODY_SIZE = 46f
    const val QUOTE_NAME_SIZE = 34f
    const val QUOTE_BODY_SIZE = 38f

    const val LINE_SPACING_MULT = 1.25f
    const val LINE_GAP = 10f
    const val EMPTY_LINE_HEIGHT = 28f
    const val SECTION_GAP = 36f

    const val PHOTO_GAP = 12f
    const val PHOTO_RADIUS = 28f
    const val SINGLE_PHOTO_HEIGHT = 760f
    const val WIDE_TOP_PHOTO_HEIGHT = 520f
    const val SMALL_PHOTO_HEIGHT = 360f

    const val QUOTE_RADIUS = 32f
    const val QUOTE_PADDING = 32f
    const val QUOTE_STROKE = 3f

    const val VIDEO_BADGE_RADIUS = 56f

    const val PARENT_AVATAR_SIZE = 96f
    const val PARENT_NAME_SIZE = 40f
    const val PARENT_HANDLE_SIZE = 32f
    const val PARENT_BODY_SIZE = 42f
    const val CONNECTOR_WIDTH = 5f
    const val QUOTE_AVATAR_SIZE = 56f
    const val BADGE_RADIUS = 17f
    const val META_SIZE = 34f
    const val METRIC_ICON = 40f
    const val METRIC_SIZE = 34f

    data class Palette(
        val background: Int,
        val text: Int,
        val muted: Int,
        val border: Int,
        val quoteBackground: Int,
        val placeholder: Int,
        val accent: Int,
    )

    val LIGHT = Palette(
        background = Color.WHITE,
        text = Color.parseColor("#0F1419"),
        muted = Color.parseColor("#536471"),
        border = Color.parseColor("#CFD9DE"),
        quoteBackground = Color.WHITE,
        placeholder = Color.parseColor("#EFF3F4"),
        accent = Color.parseColor("#1D9BF0"),
    )

    val DARK = Palette(
        background = Color.parseColor("#15202B"),
        text = Color.parseColor("#F7F9F9"),
        muted = Color.parseColor("#8B98A5"),
        border = Color.parseColor("#38444D"),
        quoteBackground = Color.parseColor("#192734"),
        placeholder = Color.parseColor("#22303C"),
        accent = Color.parseColor("#1D9BF0"),
    )

    /** Optional custom font: place a TTF at app/src/main/assets/fonts/card.ttf (e.g. Vazir) for nicer Persian. */
    const val CUSTOM_FONT_ASSET = "fonts/card.ttf"
}
