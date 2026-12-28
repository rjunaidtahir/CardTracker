package com.uaefinancial.tracker.core

import com.uaefinancial.tracker.core.CardDeck.Move
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardDeckTest {
    @Test fun the_front_card_goes_to_the_back_and_the_rest_come_forward() {
        assertEquals(listOf(0, 1, 2, 3), (0..3).map { CardDeck.depth(it, 0, 4) })
        assertEquals(listOf(3, 0, 1, 2), (0..3).map { CardDeck.depth(it, 1, 4) })
    }

    @Test fun switching_a_card_off_keeps_it_in_front() {
        assertEquals(2, CardDeck.front(listOf("b", "c", "a"), "a"))
        assertEquals("a removed card gives the first one", 0, CardDeck.front(listOf("b", "c"), "a"))
        assertEquals(0, CardDeck.front(listOf("b", "c"), null))
    }

    @Test fun up_is_next_and_down_is_the_one_before() {
        assertEquals(Move.NEXT, CardDeck.move(-90f, 0f, 3))
        assertEquals(Move.PREVIOUS, CardDeck.move(90f, 0f, 3))
        assertEquals("a short pull is enough", Move.NEXT, CardDeck.move(-32f, 0f, 3))
        assertEquals("a small slip does nothing", Move.STAY, CardDeck.move(-20f, 100f, 3))
        assertEquals("a quick flick counts", Move.NEXT, CardDeck.move(-20f, -1500f, 3))
        assertEquals("pulled up, then flicked back", Move.STAY, CardDeck.move(-20f, 1500f, 3))
    }

    @Test fun a_card_left_out_makes_way_for_the_next_one() {
        assertEquals("c", CardDeck.after(listOf("a", "b", "c"), "b"))
        assertEquals("the last one makes way for the first", "a", CardDeck.after(listOf("a", "b", "c"), "c"))
        assertEquals("the only one leaves nothing", null, CardDeck.after(listOf("a"), "a"))
        assertEquals(null, CardDeck.after(listOf("a", "b"), "gone"))
    }

    @Test fun one_card_has_no_other() {
        assertEquals(Move.STAY, CardDeck.move(-200f, 0f, 1))
        assertEquals(Move.STAY, CardDeck.move(200f, 0f, 1))
    }

    @Test fun only_the_nearest_cards_are_drawn() {
        assertTrue(CardDeck.drawn(3, 10)); assertFalse(CardDeck.drawn(4, 10)); assertTrue(CardDeck.drawn(9, 10))
    }
}
