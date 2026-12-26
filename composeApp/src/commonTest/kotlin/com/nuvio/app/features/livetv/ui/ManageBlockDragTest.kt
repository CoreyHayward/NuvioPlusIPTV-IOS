package com.nuvio.app.features.livetv.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class ManageBlockDragTest {
    private val order = listOf("a", "b", "c", "d", "e")

    @Test
    fun pickedRowsFoldIntoTheOneBeingDraggedAndOpenWhereItLands() {
        val picked = setOf("b", "d")
        assertEquals(listOf("a", "c", "d", "e"), ManageBlockDrag.lift(order, picked, "d"))
        // Dragged to the top: both land there, in their own order.
        assertEquals(listOf("b", "d", "a", "c", "e"), ManageBlockDrag.drop(listOf("d", "a", "c", "e"), listOf("b", "d"), "d"))
        // Let go before the others folded in.
        assertEquals(listOf("a", "c", "b", "d", "e"), ManageBlockDrag.drop(order, listOf("b", "d"), "d"))
    }
}
