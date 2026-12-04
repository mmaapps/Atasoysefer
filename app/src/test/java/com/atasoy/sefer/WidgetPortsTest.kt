package com.atasoy.sefer

import com.atasoy.sefer.data.Port
import com.atasoy.sefer.domain.PortRegion
import com.atasoy.sefer.widget.WidgetPorts
import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetPortsTest {
    private fun p(id: Long, region: PortRegion, sira: Int, hidden: Boolean = false) =
        Port(id = id, ad = "L$id", bolge = region, sira = sira, gizli = hidden)

    @Test
    fun anaSayfaSirasiIleAyniVeEnCok4() {
        // DAO sirasi (sira, id): bolgeler karisik gelir; ana sayfa once Istanbul, sonra Tekirdag, sonra Diger gosterir.
        val ports = listOf(
            p(1, PortRegion.TEKIRDAG, 1),
            p(2, PortRegion.ISTANBUL, 2),
            p(3, PortRegion.DIGER, 3),
            p(4, PortRegion.ISTANBUL, 4, hidden = true),
            p(5, PortRegion.ISTANBUL, 5),
            p(6, PortRegion.TEKIRDAG, 6),
            p(7, PortRegion.ISTANBUL, 7),
        )
        assertEquals(listOf(2L, 5L, 7L, 1L), WidgetPorts.pick(ports).map { it.id })
    }

    @Test
    fun azLimanVeBosListe() {
        assertEquals(listOf(3L), WidgetPorts.pick(listOf(p(3, PortRegion.DIGER, 1))).map { it.id })
        assertEquals(emptyList<Long>(), WidgetPorts.pick(emptyList()).map { it.id })
        assertEquals(emptyList<Long>(), WidgetPorts.pick(listOf(p(1, PortRegion.ISTANBUL, 1, hidden = true))).map { it.id })
    }
}
