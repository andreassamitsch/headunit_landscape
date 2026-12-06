package com.metrolist.android.ui
import org.junit.Assert.*
import org.junit.Test
class VehicleBackdropTest {
    @Test fun zeroBlurKeepsOriginal() {
        val pixels = intArrayOf(0xff000000.toInt(), 0xffffffff.toInt())
        assertArrayEquals(pixels, blurVehicleArgb(pixels, 2, 1, 0))
    }
    @Test fun flatColorStaysStableEvenAtEdges() {
        val pixels = IntArray(15) { 0xff3090cc.toInt() }
        assertArrayEquals(pixels, blurVehicleArgb(pixels, 5, 3, 10))
    }
    @Test fun blurSpreadsBrightPixelAndKeepsSourceUntouched() {
        val pixels = IntArray(25) { 0xff000000.toInt() }.apply { this[12] = 0xffffffff.toInt() }
        val out = blurVehicleArgb(pixels, 5, 5, 1)
        assertTrue((out[12] and 255) < 255)
        assertTrue((out[11] and 255) > 0)
        assertEquals(0xffffffff.toInt(), pixels[12])
        assertEquals(255, out[0] ushr 24)
    }
}
