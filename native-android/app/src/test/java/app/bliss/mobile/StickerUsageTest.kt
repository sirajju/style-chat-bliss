package app.bliss.mobile

import org.junit.Assert.assertEquals
import org.junit.Test

class StickerUsageTest {
    @Test fun recentIsByLastUseAndMostUsedByCount() {
        var uses = emptyMap<String, StickerUse>()
        uses = recordUse(uses, "a", 1); uses = recordUse(uses, "a", 2); uses = recordUse(uses, "a", 3)
        uses = recordUse(uses, "b", 4); uses = recordUse(uses, "b", 5)
        uses = recordUse(uses, "e:😀", 6)
        assertEquals(listOf("e:😀", "b", "a"), recentStickers(uses))
        assertEquals(listOf("a", "b"), mostUsedStickers(uses)) // one-offs left out
        assertEquals(3, uses.getValue("a").count)
    }

    @Test fun keepsOnlyTheMostRecentFifty() {
        var uses = emptyMap<String, StickerUse>()
        for (i in 0 until 60) uses = recordUse(uses, "s$i", i.toLong())
        assertEquals(STICKER_USAGE_LIMIT, uses.size)
        assertEquals(false, "s0" in uses)
        assertEquals(true, "s59" in uses)
    }
}
