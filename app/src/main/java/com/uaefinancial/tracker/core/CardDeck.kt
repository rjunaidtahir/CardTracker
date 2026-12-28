package com.uaefinancial.tracker.core

/** The stack of cards on the Cards screen: swipe up for the next card, down for the one before. */
object CardDeck {
    enum class Move { NEXT, PREVIOUS, STAY }

    /** 0 = the card in front, 1 = the one behind it… */
    fun depth(index: Int, front: Int, count: Int): Int = if (count <= 0) 0 else ((index - front) % count + count) % count

    /** The card shown last time, wherever it is now; the first one if it is gone. */
    fun front(keys: List<String>, shown: String?): Int = keys.indexOf(shown).coerceAtLeast(0)

    /** The card that comes to the front when [leaving] is left out of totals; null when there is no other. */
    fun after(keys: List<String>, leaving: String): String? {
        val at = keys.indexOf(leaving)
        return if (at < 0 || keys.size < 2) null else keys[(at + 1) % keys.size]
    }

    /** Cards worth drawing: the four nearest, and the last one, which has just gone to the back. */
    fun drawn(depth: Int, count: Int): Boolean = depth <= 3 || depth == count - 1

    /** What letting go means, in dp: [pulled] is how far the finger went (up is negative), [speed] how fast per second. */
    fun move(pulled: Float, speed: Float, count: Int): Move {
        val flick = kotlin.math.abs(speed) > 700f && pulled * speed > 0
        if (kotlin.math.abs(pulled) < 48f && !flick) return Move.STAY
        return if (count < 2) Move.STAY else if (pulled > 0) Move.PREVIOUS else Move.NEXT
    }
}
