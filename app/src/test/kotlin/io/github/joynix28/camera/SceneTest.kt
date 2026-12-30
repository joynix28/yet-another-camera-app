// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera

import io.github.joynix28.camera.core.Back
import io.github.joynix28.camera.core.Trick
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Each scene has its program, and each program its name. */
class SceneTest {
    private val folder = File("src/main/assets/scene")
    @Test fun everyNameHasItsProgram() { val names = Trick.entries.mapNotNull { it.scene } + Back.entries.mapNotNull { it.scene }; for (n in names) assertTrue(n, File(folder, "$n.glsl").exists()); val files = listOf("trick", "back").flatMap { d -> File(folder, d).list()!!.map { "$d/${it.removeSuffix(".glsl")}" } }; assertEquals(names.toSet(), files.toSet()) }
    @Test fun theFirstTricksKeepTheirPlace() { assertEquals(listOf("NONE", "MIRROR", "FOUR", "KALEIDO", "FISHEYE", "MOSAIC", "GLITCH", "SKETCH"), Trick.entries.filter { it.scene == null }.map { it.name }); assertNull(Back.NONE.scene) }
    @Test fun whoeverLooksForSomebodySaysSo() { for (t in Trick.entries) t.scene?.let { val s = File(folder, "$it.glsl").readText(); assertEquals(t.name, s.contains("mass(") || s.contains("soft"), t.who) } }
    @Test fun coloursOfPaper() { val i = Back.tints.indexOf(0xE5383B); assertArrayEquals(floatArrayOf(.997f, .755f, .898f), Back.pick(i), .01f); assertArrayEquals(Back.pick(0), Back.pick(-4), 0f) }
}
