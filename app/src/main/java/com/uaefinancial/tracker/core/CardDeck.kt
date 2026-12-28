package com.uaefinancial.tracker.core

/** The stack of cards on the Cards screen: swipe up for the next card, down to open them all. */
object CardDeck {
    enum class Move { NEXT, OPEN, STAY }

    /** 0 = the card in front, 1 = the one behind it… */
    fun depth(index: Int, front: Int, count: Int): Int = if (count <= 0) 0 else ((index - front) % count + count) % count

    /** The card shown last time, wherever it is now (switching a card off moves it to the end); the first one if it is gone. */
    fun front(keys: List<String>, shown: String?): Int = keys.indexOf(shown).coerceAtLeast(0)

    /** Cards worth drawing: the four nearest, and the last one, which has just gone to the back. */
    fun drawn(depth: Int, count: Int): Boolean = depth <= 3 || depth == count - 1

    /** What letting go means, in dp: [pulled] is how far the finger went (up is negative), [speed] how fast per second. */
    fun move(pulled: Float, speed: Float, count: Int): Move {
        val flick = kotlin.math.abs(speed) > 700f && pulled * speed > 0
        if (kotlin.math.abs(pulled) < 48f && !flick) return Move.STAY
        return if (pulled > 0) Move.OPEN else if (count > 1) Move.NEXT else Move.STAY
    }
}
