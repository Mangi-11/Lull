package io.github.mangi.lull.hook.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawerItemsListTypeTest {
    data class FakeDrawerItem(val id: String)

    companion object {
        @JvmStatic
        fun mapFakeItemId(item: FakeDrawerItem): String = item.id
    }

    @Test
    fun `filterItems returns concrete ArrayList assignable to R8 ArrayList parameters and tracks revision`() {
        val mapper = Companion::class.java.getDeclaredMethod("mapFakeItemId", FakeDrawerItem::class.java)
            .takeIf { java.lang.reflect.Modifier.isStatic(it.modifiers) }
            ?: DrawerItemsListTypeTest::class.java.getDeclaredMethod("mapFakeItemId", FakeDrawerItem::class.java)
        val classifier = DrawerItemsTargets.ItemClassifier(mapper)

        val raw = arrayListOf(
            FakeDrawerItem("profile"),
            FakeDrawerItem("premium"),
            FakeDrawerItem("money"),
            FakeDrawerItem("settings"),
        )
        assertNull(DrawerItemsTargets.DrawerListRevisions.revisionOf(raw))
        assertTrue(classifier.isDrawerItemsList(raw))

        val filtered = classifier.filterItems(raw, setOf("premium", "money", "settings"), revision = 7)
        // Must be concrete java.util.ArrayList (for R8-strengthened ArrayList params) and preserve protected "settings".
        assertSame(ArrayList::class.java, filtered.javaClass)
        assertTrue(ArrayList::class.java.isInstance(filtered))
        assertEquals(
            listOf(FakeDrawerItem("profile"), FakeDrawerItem("settings")),
            filtered,
        )
        assertEquals(7, DrawerItemsTargets.DrawerListRevisions.revisionOf(filtered))

        val unhidden = classifier.filterItems(raw, emptySet(), revision = 8)
        assertSame(ArrayList::class.java, unhidden.javaClass)
        assertEquals(raw, unhidden)
        assertEquals(8, DrawerItemsTargets.DrawerListRevisions.revisionOf(unhidden))
    }
}
