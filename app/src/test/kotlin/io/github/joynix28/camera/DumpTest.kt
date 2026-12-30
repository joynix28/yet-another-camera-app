// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera

import io.github.joynix28.camera.hunt.Dump
import io.github.joynix28.camera.hunt.Find
import io.github.joynix28.camera.hunt.Gain
import io.github.joynix28.camera.hunt.Vendor
import io.github.joynix28.camera.hunt.Way
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** With what a phone really answered to dumpsys media.camera, to which a few settings of a maker were added. */
class DumpTest {
    private val text = javaClass.getResource("/dump.txt")!!.readText()

    @Test fun theCameraInUseIsRead() {
        val s = Dump.read(text).single(); assertEquals("10", s.camera); assertEquals("io.github.joynix28.camera", s.app); assertEquals(0, s.mode); assertEquals(3, s.streams.size); assertEquals(2 to 30, s.rate)
        assertEquals(listOf(0x1, 0x21, 0x23), s.streams.map { it.format }); assertEquals(1280, s.streams[1].w); assertEquals(0x20033L, s.streams[1].usage)
    }
    @Test fun theMakersSettingsAreReadAndNothingAboutThePerson() {
        val t = Dump.read(text).single().tags; assertEquals("i[163]", t["xiaomi.app.module"]); assertEquals("b[99,111,109,46,97,46,98,99,0]", t["com.xiaomi.sessionparams.clientName"]); assertEquals("l[0]", t["org.codeaurora.qcamera3.sessionParameters.EISMode"])
        assertTrue(t.keys.none { it.contains("gps") || it.startsWith("android.") })
    }
    @Test fun everyNameTheDriverKnows() { val n = Dump.names(text); assertEquals('i', n["com.google.internal.hdrplus.PayloadFrames"]); assertEquals('b', n["com.google.internal.ProcessingMode"]); assertTrue(n.size >= 9) }
    @Test fun whatIsUsualTeachesNothing() = assertTrue(Dump.ways(Dump.read(text).single()).isEmpty())
    @Test fun theWholeSensorAndAFastFilmAreLearnt() {
        val s = Dump.read(text.replace("Operation mode: NORMAL (0)", "Operation mode: CUSTOM (36865)").replace("Dims: 1280 x 960, format 0x23", "Dims: 8192 x 6144, format 0x23").replace("[2 30 ]", "[60 60 ]").replace("Dims: 1280 x 960, format 0x1,", "Dims: 3840 x 2160, format 0x22,").replace("0x20930", "0x30000")).single()
        val w = Dump.ways(s); assertEquals(setOf(Gain.PHOTO, Gain.FILM), w.map { it.first }.toSet()); val p = w.first { it.first == Gain.PHOTO }.second; assertEquals(0x9001, p.mode); assertEquals(8192 to 6144, p.w to p.h); assertEquals("i[163]", p.session["xiaomi.app.module"]); assertFalse(p.session.keys.any { it.contains("processId") })
        assertEquals(60, w.first { it.first == Gain.FILM }.second.fps); assertEquals(listOf(s), Dump.of(Dump.write(listOf(s))))
    }
    @Test fun aWayIsKeptAsItIs() { val w = Way("0", 0x9001, 8160, 6144, 0x100, 3L or (1L shl 20), 0, "4", mapOf("a.b" to "?[1]"), mapOf("c" to "b[1,2]"), true); val f = Find(Gain.PHOTO, w, "4", "photo.4", "x"); assertEquals(listOf(f), Find.all(Find.write(listOf(f)))); assertTrue(Find.all("").isEmpty()) }
    @Test fun numbersAndWords() { assertEquals(listOf(1.0, -2.5), Vendor.numbers("f[1,-2.5]")); assertEquals("b[97,98,0]", Vendor.words("ab")); assertEquals(1, Vendor.offers("i[33,8192,6144,0,33,100,100,1]").size) }
}
