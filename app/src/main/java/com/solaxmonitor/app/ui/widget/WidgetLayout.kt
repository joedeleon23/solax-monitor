package com.solaxmonitor.app.ui.widget

import kotlin.math.max

// Plain Kotlin without Android classes, so ordinary unit tests can call everything in this file.
// Widgets cannot measure text, so these functions estimate what fits. Lengths are in dp, text sizes in sp.

const val GAP = 6f
const val CARD_PADDING = 6f
const val SMALL_TEXT = 11f

/** Below this height, times the font scale, a card puts its label and value on one line. */
const val STACKED_CARD_HEIGHT = 40f
private const val INLINE_CARD_HEIGHT = 26f
private const val INLINE_CARD_WIDTH = 100f
private const val MIN_CARD_WIDTH = 70f

private const val MIN_VALUE_TEXT = 11f
private const val MAX_VALUE_TEXT = 32f
private const val MAX_SMALL_TEXT = 15f

/** Share of the card height that one label or note line may take. */
private const val SMALL_TEXT_SHARE = 0.15f
private const val LINE_HEIGHT = 1.3f

// Average character width as a share of the text size, a little on the wide side.
private const val REGULAR_CHAR = 0.52f
private const val BOLD_CHAR = 0.58f

fun textWidth(text: String, fontScale: Float, size: Float = SMALL_TEXT): Float =
    text.length * REGULAR_CHAR * size * fontScale

/**
 * Rewraps rows that are too narrow for their cards, then leaves out the last rows that do not fit.
 * A missing card is better than a number that is cut off. Each row has a [GAP] above it.
 */
fun <T> arrangeCards(rows: List<List<T>>, width: Float, height: Float, fontScale: Float): List<List<T>> {
    val columns = ((width + GAP) / (MIN_CARD_WIDTH * fontScale + GAP)).toInt().coerceAtLeast(1)
    val wrapped = if (rows.all { it.size <= columns }) rows else rows.flatten().chunked(columns)
    val narrowest = cardWidth(width, wrapped.maxOf { it.size })
    val minHeight = if (narrowest >= INLINE_CARD_WIDTH * fontScale) INLINE_CARD_HEIGHT else STACKED_CARD_HEIGHT
    return wrapped.take((height / (minHeight * fontScale + GAP)).toInt().coerceAtLeast(1))
}

fun cardWidth(rowWidth: Float, cards: Int): Float = (rowWidth - GAP * (cards - 1)) / cards

/** Size in sp for labels and notes: [SMALL_TEXT], or larger if a line of [length] characters still fits. */
fun smallTextSize(length: Int, width: Float, height: Float, fontScale: Float): Float = minOf(
    width / (max(length, 1) * REGULAR_CHAR * fontScale),
    height * SMALL_TEXT_SHARE / fontScale,
    MAX_SMALL_TEXT,
).coerceAtLeast(SMALL_TEXT)

/** The largest text size, in sp, at which a bold value of [length] characters fits. */
fun valueTextSize(length: Int, width: Float, height: Float, fontScale: Float): Float = minOf(
    width / (max(length, 1) * BOLD_CHAR * fontScale),
    height / (LINE_HEIGHT * fontScale),
    MAX_VALUE_TEXT,
).coerceAtLeast(MIN_VALUE_TEXT)
