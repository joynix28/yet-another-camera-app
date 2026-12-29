// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.core

/** How a mode takes its pictures. */
enum class Kind { STILL, BURST, SPHERE, FILM, FAST, DUO }

/** Where a mode is found: under the thumb, or in the drawer, by family. */
enum class Family { MAIN, FILM, AROUND, CREATE, FINE }

/** Four modes are always in sight. The Photo mode deals with backlight, movement and darkness by itself. */
enum class Mode(val kind: Kind, val family: Family) {
    VIDEO(Kind.FILM, Family.MAIN), AUTO(Kind.STILL, Family.MAIN), PORTRAIT(Kind.BURST, Family.MAIN), NIGHT(Kind.BURST, Family.MAIN),
    CINEMA(Kind.FILM, Family.FILM), DUO(Kind.DUO, Family.FILM), SLOW(Kind.FAST, Family.FILM), LAPSE(Kind.FILM, Family.FILM),
    SPHERE(Kind.SPHERE, Family.AROUND), PANORAMA(Kind.SPHERE, Family.AROUND),
    TRAILS(Kind.BURST, Family.CREATE), MACRO(Kind.STILL, Family.CREATE), SCAN(Kind.BURST, Family.CREATE),
    PRO(Kind.STILL, Family.FINE), HIRES(Kind.STILL, Family.FINE);

    val films get() = kind == Kind.FILM || kind == Kind.FAST || kind == Kind.DUO

    companion object { val main = entries.filter { it.family == Family.MAIN } }
}
