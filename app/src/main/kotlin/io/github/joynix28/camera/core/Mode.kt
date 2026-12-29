// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.core

/** How a mode takes its pictures. */
enum class Kind { STILL, BURST, SPHERE, FILM, FAST, DUO }

/** The order here is the order at first start. */
enum class Mode(val kind: Kind) {
    NIGHT(Kind.BURST), PORTRAIT(Kind.BURST), AUTO(Kind.STILL), VIDEO(Kind.FILM), DUO(Kind.DUO),
    BACKLIGHT(Kind.BURST), ACTION(Kind.BURST), SPHERE(Kind.SPHERE), PANORAMA(Kind.SPHERE), TRAILS(Kind.BURST), MACRO(Kind.STILL),
    SLOW(Kind.FAST), LAPSE(Kind.FILM), HIRES(Kind.STILL), SCAN(Kind.BURST), PRO(Kind.STILL);

    val films get() = kind == Kind.FILM || kind == Kind.FAST || kind == Kind.DUO

    companion object {
        /** Whatever was saved, every mode is in the list once, and AUTO is never hidden. */
        fun order(saved: String): List<Mode> { val s = saved.split(',').mapNotNull { n -> entries.find { it.name == n } }.distinct(); return s + entries.filter { it !in s } }
        fun shown(order: List<Mode>, hidden: Set<String>) = order.filter { it == AUTO || it.name !in hidden }
    }
}
