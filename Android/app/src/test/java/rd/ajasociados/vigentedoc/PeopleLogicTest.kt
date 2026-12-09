package rd.ajasociados.vigentedoc

import org.junit.Assert.assertEquals
import org.junit.Test

class PeopleLogicTest {
    @Test
    fun initialsFromNames() {
        assertEquals("DJ", personInitials("Danilo Jiménez"))
        assertEquals("M", personInitials("María"))
        assertEquals("AM", personInitials("Ana María López"))
        assertEquals("?", personInitials("   "))
        assertEquals("ÁE", personInitials("  álvaro   esteban "))
    }

    @Test
    fun sortDocumentsForOwnerFiltersAndOrdersByCategoryThenTitle() {
        val memberIds = setOf("m1")
        val d1 = PersonalDocument(id = "1", kind = DocKind.VISA, owner = null)
        val d2 = PersonalDocument(id = "2", kind = DocKind.ID_CARD, owner = null)
        val d3 = PersonalDocument(id = "3", kind = DocKind.LICENSE, owner = "unknown-id")
        val d4 = PersonalDocument(id = "4", kind = DocKind.PASSPORT, owner = "m1")
        val d5 = PersonalDocument(id = "5", kind = DocKind.BIRTH, owner = null)

        val mine = sortDocumentsForOwner(listOf(d1, d2, d3, d4, d5), owner = null, memberIds = memberIds)
        // Unknown owner falls back to main user (owner == null), member "m1" is excluded.
        assertEquals(4, mine.size)
        // Identity category comes before Travel and Vehicle; within Identity, sorted by displayTitle.
        assertEquals(DocCategory.IDENTITY, mine[0].kind.category)
        assertEquals(DocCategory.IDENTITY, mine[1].kind.category)
        assertEquals(DocCategory.TRAVEL, mine[2].kind.category)
        assertEquals(DocCategory.VEHICLE, mine[3].kind.category)

        val memberDocs = sortDocumentsForOwner(listOf(d1, d2, d3, d4, d5), owner = "m1", memberIds = memberIds)
        assertEquals(listOf("4"), memberDocs.map { it.id })
    }
}
