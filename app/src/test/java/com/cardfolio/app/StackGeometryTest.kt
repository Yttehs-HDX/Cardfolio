package com.cardfolio.app

import org.junit.Assert.assertEquals
import org.junit.Test

class StackGeometryTest {
    private val front = 200
    private val peek = 52

    @Test fun contentHeightIsFrontPlusOnePeekPerCardBehind() {
        assertEquals(0, stackContentHeight(front, peek, 0))
        assertEquals(front, stackContentHeight(front, peek, 1))
        assertEquals(front + peek, stackContentHeight(front, peek, 2))
        assertEquals(front + 4 * peek, stackContentHeight(front, peek, 5))
        assertEquals(front + 19 * peek, stackContentHeight(front, peek, 20))
    }

    @Test fun emptyStackHasNoContentHeight() {
        assertEquals(0, stackContentHeight(frontHeightPx = 480, peekPx = 64, count = 0))
    }
}
