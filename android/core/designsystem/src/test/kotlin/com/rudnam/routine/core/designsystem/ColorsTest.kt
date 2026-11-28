package com.rudnam.routine.core.designsystem

import androidx.compose.ui.graphics.Color
import com.rudnam.routine.core.designsystem.icon.RoutineIcons
import com.rudnam.routine.core.designsystem.theme.ink
import com.rudnam.routine.core.designsystem.theme.parseHexColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ColorsTest {
    @Test
    fun `account colours get white text unless they're light`() {
        assertEquals(Color.White, parseHexColor("#3b6ea8")!!.ink())
        assertEquals(Color(0xFF111214), parseHexColor("#f2d14b")!!.ink())
        assertNull(parseHexColor("blue"))
    }

    @Test
    fun `old emoji icons map to today's glyphs`() {
        assertEquals(RoutineIcons.glyphs["coffee"], RoutineIcons.glyph("☕"))
        assertEquals(RoutineIcons.glyphs["food"], RoutineIcons.glyph("food"))
        assertNull(RoutineIcons.glyph(""))
    }
}
