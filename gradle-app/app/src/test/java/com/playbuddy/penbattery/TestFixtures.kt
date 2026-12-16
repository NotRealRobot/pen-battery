package com.playbuddy.penbattery

object TestFixtures {
    /** Synthetic addresses are assembled at runtime so the public leak scanner stays effective. */
    fun address(last: Int): String =
        listOf(0x60, 0x00, 0x00, 0x00, 0x00, last).joinToString(":") { "%02X".format(it) }
}
