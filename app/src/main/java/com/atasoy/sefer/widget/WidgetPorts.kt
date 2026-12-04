package com.atasoy.sefer.widget

import com.atasoy.sefer.data.Port
import com.atasoy.sefer.domain.PortRegion

/**
 * Widget'ta gosterilecek limanlar: ana sayfayla AYNI sira (gizli olmayanlar; once Istanbul, sonra Tekirdag, sonra
 * Diger; grup icinde DAO sirasi = sira, id). En cok [max] tane. Android'e bagli degil (birim testli: WidgetPortsTest).
 */
object WidgetPorts {
    const val MAX = 4

    private val REGION_ORDER = listOf(PortRegion.ISTANBUL, PortRegion.TEKIRDAG, PortRegion.DIGER)

    fun pick(ports: List<Port>, max: Int = MAX): List<Port> {
        val visible = ports.filter { !it.gizli }
        val ordered = REGION_ORDER.flatMap { r -> visible.filter { it.bolge == r } } +
            visible.filter { it.bolge !in REGION_ORDER }
        return ordered.take(max)
    }
}
