package com.dhiva404.textra

import com.dhiva404.textra.domain.ForegroundParser
import org.junit.Assert.assertEquals
import org.junit.Test

class ForegroundParserTest {
    @Test fun android12TopResumed() {
        val d = "  topResumedActivity=ActivityRecord{1a2b3c u0 com.windspace.golgenbende/.MainActivity t42}\n  mFocusedApp=..."
        assertEquals("com.windspace.golgenbende", ForegroundParser.parse(d))
    }
    @Test fun olderResumedFormat() {
        val d = "    mResumedActivity: ActivityRecord{deadbeef u0 com.example.game/com.example.game.Main t7}"
        assertEquals("com.example.game", ForegroundParser.parse(d))
    }
    @Test fun noResumedActivityGivesEmpty() = assertEquals("", ForegroundParser.parse("nothing useful here"))
    @Test fun secondaryUserStillParsed() {
        assertEquals("com.a.b", ForegroundParser.parse("topResumedActivity=ActivityRecord{f1 u10 com.a.b/.X t1}"))
    }
}
