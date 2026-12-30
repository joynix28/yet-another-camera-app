// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera

import io.github.joynix28.camera.ai.Coach
import io.github.joynix28.camera.ai.Model
import io.github.joynix28.camera.ai.Models
import io.github.joynix28.camera.ai.Refusal
import io.github.joynix28.camera.ai.Rota
import io.github.joynix28.camera.ai.Task
import io.github.joynix28.camera.core.*
import io.github.joynix28.camera.lab.Turns
import io.github.joynix28.camera.save.Xmp
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class CoreTest {
    private val times = 20_000L..30_000_000_000L; private val isos = 50..12800

    @Test fun nightIsLongerBrighterAndWithinTheSensor() {
        val s = Exposure.night(33_333_333, 3200, false, times, isos)
        assertTrue(s.time in 60_000_000L..77_000_000L); assertTrue(s.iso in isos); assertTrue(s.frames in 8..13)
        assertTrue("brighter", s.time.toDouble() * s.iso * s.gain > 33_333_333.0 * 3200 * 1.2)
        val still = Exposure.night(33_333_333, 3200, true, times, isos); assertTrue(still.time > s.time && still.iso < s.iso)
    }
    @Test fun thePhotoModeDecides() {
        val sun = Recipes.auto(2_000_000, 60, times, isos, .02f, .001f, 0f, false, false); assertFalse(sun.night); assertTrue(sun.shot.frames <= 4 && sun.tone.shadows < .3f)
        val back = Recipes.auto(4_000_000, 60, times, isos, .3f, .12f, 0f, false, false); assertTrue("darker frames", back.shot.time.toDouble() * back.shot.iso < 4_000_000.0 * 60 * .6); assertTrue(back.tone.gain > 1.5f && back.tone.shadows > .4f)
        val child = Recipes.auto(20_000_000, 400, times, isos, .02f, .001f, .5f, false, false); assertTrue(child.shot.time <= 1_000_000_000L / 300); assertTrue(child.shot.iso <= 3200)
        assertTrue(Recipes.auto(40_000_000, 3200, times, isos, .3f, 0f, 0f, false, false).night)
        val r = Recipes.auto(10_000_000, 100, times, isos, .02f, .001f, 0f, false, true); assertTrue("a raw frame keeps room above", r.shot.time.toDouble() * r.shot.iso < 10_000_000.0 * 100 * .8)
    }
    private fun look(s: Style, r: Float, g: Float, b: Float, a: Adjust = Adjust(), k: Float = 1f) = floatArrayOf(r, g, b).also { Looks.paint(it, s.grade, k, a) }
    @Test fun aStyleThatChangesNothing() {
        val n = Looks.N; val t = Looks.table(Style.NATURAL, 1f, Adjust()); for (i in intArrayOf(0, 17, n * 9 + 4, n * n * 20 + n * 3 + 30, n * n * n - 1)) { val want = intArrayOf(i % n, i / n % n, i / n / n); for (k in 0..2) assertEquals(want[k] * 255f / (n - 1), (t[i * 3 + k].toInt() and 255).toFloat(), 1f) }
        assertFalse(Looks.changes(Style.NATURAL, 1f, Adjust())); assertFalse(Looks.changes(Style.VIVID, 0f, Adjust())); assertTrue(Looks.changes(Style.NATURAL, 1f, Adjust(warm = .2f)))
    }
    @Test fun everyStyleKeepsLightInOrder() { for (s in Style.entries) { var last = -1f; for (i in 0..64) { val c = look(s, i / 64f, i / 64f, i / 64f); val l = .299f * c[0] + .587f * c[1] + .114f * c[2]; assertTrue("$s goes back at $i", l >= last - .004f); last = l }; assertTrue("$s stays bright", last > .9f) } }
    @Test fun stylesDoWhatTheySay() {
        fun chroma(c: FloatArray): Float = c.maxOrNull()!! - c.minOrNull()!!
        val base = floatArrayOf(.6f, .45f, .35f); val v = look(Style.VIVID, .6f, .45f, .35f); assertTrue(chroma(v) > chroma(base) * 1.2f); assertTrue(chroma(look(Style.CLASSIC, .6f, .45f, .35f)) < chroma(v) * .8f)
        for (s in Style.entries.filter { it.shelf == Shelf.MONO && it != Style.SEPIA && it != Style.MONO_BLUE }) assertTrue("$s", chroma(look(s, .8f, .2f, .3f)) < .01f)
        val dark = look(Style.CINE, .2f, .2f, .2f); val light = look(Style.CINE, .7f, .7f, .7f); assertTrue("cold shadows, warm lights", dark[2] > dark[0] && light[0] > light[2])
        val half = look(Style.VIVID, .6f, .45f, .35f, k = .5f); assertEquals((base[0] + v[0]) / 2, half[0], .002f); assertTrue(look(Style.NATURAL, .1f, .1f, .1f, Adjust(shadows = 1f))[0] > .15f); assertEquals(1f, look(Style.NATURAL, 1f, 1f, 1f, Adjust(shadows = 1f, lights = 1f, contrast = 1f))[1], .01f)
    }
    @Test fun aTableFromAnotherProgram() {
        val swap = buildString { appendLine("TITLE \"swap\""); appendLine("# made here"); appendLine("LUT_3D_SIZE 2"); for (b in 0..1) for (g in 0..1) for (r in 0..1) appendLine("$b $g $r") }; val t = Cube.read(swap.lineSequence())!!; val c = Cube.at(t, .8f, .4f, .1f); assertEquals(.1f, c[0], .01f); assertEquals(.4f, c[1], .01f); assertEquals(.8f, c[2], .01f)
        assertNull(Cube.read(sequenceOf("hello"))); assertNull(Cube.read(sequenceOf("LUT_3D_SIZE 2", "0 0 0"))); assertNull(Cube.read(sequenceOf("LUT_1D_SIZE 2", "0 0 0", "1 1 1"))); val half = Looks.table(t, .5f, Adjust()); val i = 32 * 3; assertEquals(128f, (half[i].toInt() and 255).toFloat(), 1.5f)
    }
    @Test fun greyStaysGreyWhereColoursMix() { for (s in Style.entries) s.grade.mix?.let { m -> for (r in 0..2) assertEquals("$s", 1f, m[r * 3] + m[r * 3 + 1] + m[r * 3 + 2], .001f) } }
    @Test fun aWideApertureBlursMore() { assertEquals(0f, Aperture.blur(16f), 0f); var last = 2f; for (f in Aperture.stops) { val b = Aperture.blur(f); assertTrue(b <= last && b in 0f..1f); last = b }; assertEquals("f/1.4", Aperture.words(1.4f)); assertEquals("f/2", Aperture.words(2f)); assertEquals("f/16", Aperture.words(16f)) }
    @Test fun hdrByHand() { val on = Recipes.auto(4_000_000, 60, times, isos, .02f, 0f, 0f, false, false, Hdr.ON); val off = Recipes.auto(4_000_000, 60, times, isos, .3f, .12f, 0f, false, false, Hdr.OFF); assertTrue(on.tone.shadows > off.tone.shadows + .2f); assertTrue("keeps the sky", on.shot.time.toDouble() * on.shot.iso < off.shot.time.toDouble() * off.shot.iso) }
    @Test fun aMovingPhotoSaysWhereItsFilmIs() { val x = Xmp.moving(1234, 1_500_000); assertTrue(x.contains("MotionPhoto=\"1\"") && x.contains("Item:Length=\"1234\"") && x.contains("TimestampUs=\"1500000\"")); val j = byteArrayOf(-1, -40, -1, -31, 0, 4, 1, 2, -1, -39); assertTrue(Xmp.into(j, x).size > j.size + x.length) }
    @Test fun tasteOnlyMovesWhatItSays() { val t = Tone(sharpen = .3f, clean = .5f, chroma = 1f, contrast = .3f); assertEquals(t, Taste().on(t)); assertTrue(Taste(sharp = Level.HIGH).on(t).sharpen > .5f); assertEquals(0f, Taste(contrast = Level.LOW).on(t).contrast, 0f) }
    /** The three cameras of the back, when the phone does not join them. */
    @Test fun theZoomChoosesTheLens() {
        val l = listOf(Lenses.Reach("0", 1f, 1f, 10f), Lenses.Reach("2", .6f, 1f, 10f), Lenses.Reach("3", 2.6f, 1f, 10f)); assertEquals("2", Lenses.route(.6f, l, null).id); assertEquals("2", Lenses.route(.95f, l, null).id); assertEquals("0", Lenses.route(1f, l, "2").id); assertEquals("0", Lenses.route(.98f, l, "0").id); assertEquals("0", Lenses.route(2.5f, l, "0").id); assertEquals("3", Lenses.route(2.6f, l, "0").id); assertEquals("3", Lenses.route(2.55f, l, "3").id); assertEquals("3", Lenses.route(50f, l, "3").id)
    }
    @Test fun exposureWords() { assertEquals("1/250", Exposure.words(4_000_000)); assertEquals("2 s", Exposure.words(2_000_000_000)); assertEquals("0.5 s", Exposure.words(500_000_000)) }
    @Test fun lightOnTheUsualScale() { assertEquals(15f, Exposure.ev100(1_000_000_000L / 125, 100, 16f), .2f) }

    /** The Xiaomi 15 as documented: 23, 14 and 60 mm. */
    @Test fun lensesOfOneCameraThatZooms() { val s = Lenses.steps(Lens("0", 23f, .6f, 20f, listOf(23f, 14f, 60f)), emptyList()); assertEquals(listOf(".6", "1", "2.6"), s.map { it.label }); assertTrue(s.all { it.camera == "0" }) }
    @Test fun lensesOpenedOneByOne() { val s = Lenses.steps(Lens("0", 23f, 1f, 10f), listOf(Lens("2", 14f), Lens("3", 60f))); assertEquals(listOf("2" to 1f, "0" to 1f, "0" to 2f, "3" to 1f).map { it.first }.toSet(), s.map { it.camera }.toSet()); assertEquals("2", s.first().camera) }
    @Test fun oneLensIsEnough() { assertEquals(listOf("1", "2"), Lenses.steps(Lens("0", 26f, 1f, 8f), emptyList()).map { it.label }) }

    private fun r(yaw: Float, pitch: Float): FloatArray { val cy = cos(yaw); val sy = sin(yaw); val c = cos(pitch); val s = sin(pitch); return floatArrayOf(cy, -sy * s, -sy * c, -sy, -cy * s, -cy * c, 0f, c, -s) }
    @Test fun whereThePhoneLooks() { val a = Targets.aim(Targets.ahead(r(.7f, .3f))); assertEquals(.7f, a.yaw, 1e-3f); assertEquals(.3f, a.pitch, 1e-3f); val l = Targets.aim(Targets.ahead(Targets.level(r(.7f, .3f), .7f))); assertEquals(0f, l.yaw, 1e-3f); assertEquals(.3f, l.pitch, 1e-3f) }
    @Test fun aPointAheadIsInTheMiddle() { val m = r(.5f, .2f); val (x, y) = Targets.onScreen(Aim(.5f, .2f).vector(), m, 1f, 1.25f)!!; assertEquals(.5f, x, 1e-3f); assertEquals(.5f, y, 1e-3f); val (x2, y2) = Targets.onScreen(Aim(.6f, .3f).vector(), m, 1f, 1.25f)!!; assertTrue(x2 > .5f && y2 < .5f); assertNull(Targets.onScreen(Aim(.5f + 3.1f, 0f).vector(), m, 1f, 1.25f)) }
    @Test fun theSphereHasNoHole() {
        val fx = 1.0f; val fy = 1.27f; val aims = Targets.sphere(fx, fy); assertTrue("${aims.size} photos", aims.size in 18..40); val ms = aims.map { r(it.yaw, it.pitch) }
        for (i in 0 until 4000) { val z = 1 - 2 * (i + .5f) / 4000; val a = i * 2.39996f; val k = kotlin.math.sqrt(1 - z * z); val v = floatArrayOf(k * cos(a), k * sin(a), z); assertTrue("hole at ${Targets.aim(v)}", ms.any { m -> Targets.onScreen(v, m, fx, fy)?.let { (x, y) -> x in .02f..0.98f && y in .02f..0.98f } == true }) }
    }
    @Test fun theRowGoesAllAround() { val l = Targets.row(1f); assertTrue(l.size in 9..12); assertTrue(l.all { it.pitch == 0f }) }

    private fun scene(ev: Float = 8f, mean: Float = .4f, black: Float = .01f, white: Float = .005f, faces: Int = 0, size: Float = 0f, edge: Boolean = false, roll: Float = 0f, shake: Float = 1f, zoom: Float = 1f) = Scene(mean, black, white, 200f, ev, 10_000_000, faces, size, edge, roll, shake, false, zoom, false)
    @Test fun advice() {
        assertNull(Advice.think(scene(), Mode.AUTO)); assertEquals(Tip.DARK, Advice.think(scene(ev = .5f), Mode.AUTO)); assertNull(Advice.think(scene(ev = .5f), Mode.NIGHT))
        assertEquals(Tip.CROOKED, Advice.think(scene(roll = 4f), Mode.AUTO)); assertNull(Advice.think(scene(roll = 30f), Mode.AUTO)); assertEquals(Tip.FACE_CUT, Advice.think(scene(faces = 1, size = .1f, edge = true), Mode.AUTO))
    }
    @Test fun adviceWaitsToBeSureAndDoesNotNag() { val a = Advice(); val d = scene(ev = .5f); assertNull(a.hear(d, Mode.AUTO, 0)); assertNull(a.hear(d, Mode.AUTO, 500)); assertEquals(Tip.DARK, a.hear(d, Mode.AUTO, 1300)); assertEquals(Tip.DARK, a.hear(d, Mode.AUTO, 4000)); assertNull(a.hear(d, Mode.AUTO, 7000)) }

    @Test fun theFilmOfAMovingPhotoFindsItsPlace() {
        val empty = Xmp.moving(0, 0); val full = Xmp.moving(98_765_432, 1_234_567); assertEquals(empty.toByteArray().size, full.toByteArray().size); assertTrue(empty.contains("GCamera:MotionPhoto=\"0\""))
        val exif = byteArrayOf(-1, -31, 0, 8, 69, 120, 105, 102, 0, 0); val j = byteArrayOf(-1, -40) + exif + byteArrayOf(-1, -37, 1, 2, 3); val o = Xmp.into(j, empty); val at = Xmp.place(o, o.size)
        assertEquals(j.size + empty.toByteArray().size + 33, o.size); assertEquals(-31, o[13].toInt()); assertEquals(12 + 33, at); val f = full.toByteArray(); f.copyInto(o, at); assertTrue(String(o).contains("Item:Length=\"98765432\"")); assertEquals(-1, Xmp.place(o, o.size)); assertEquals(3, o.last().toInt()); assertEquals(-1, Xmp.place(j, j.size))
    }
    @Test fun lastBuildIsRead() { assertEquals(31, io.github.joynix28.camera.save.Update.number("{\"body\":\"Version 0.1.0, build 31, commit abc\"}")); assertNull(io.github.joynix28.camera.save.Update.number("{}")) }
    @Test fun speedsAreReadable() { assertEquals("1/100 s", io.github.joynix28.camera.save.Borders.speed(10_000_000)); assertEquals("2.0 s", io.github.joynix28.camera.save.Borders.speed(2_000_000_000)) }
    @Test fun wheelsAreObeyed() {
        val t = 50_000L..10_000_000_000L; val i = 50..12800; val a = Recipes.hand(8_000_000, 100, t, i, true, .1f, .1f, 0f, true, true); assertEquals(8_000_000L, a.shot.time); assertEquals(100, a.shot.iso); assertTrue(a.shot.frames > 3); assertEquals(1f, a.shot.gain)
        assertEquals(1, Recipes.hand(2_000_000_000, 100, t, i, true, .1f, .1f, 0f, true, true).shot.frames)
    }
    @Test fun fourModesInSight() { assertEquals(listOf(Mode.VIDEO, Mode.AUTO, Mode.PORTRAIT, Mode.NIGHT), Mode.main) }
    @Test fun panes() { val c = Panes.cut(9f / 16, 9f / 8); assertEquals(.25f, c.y0, 1e-3f); assertEquals(0f, c.x0, 1e-3f); val (a, b) = Panes.of(DuoLook.INSET, 1f, 0f); assertEquals(1f, a.w, 0f); assertEquals(1f, b.x + b.w, 1e-3f) }
    @Test fun masksAreTurnedBack() { val n = 4; val up = FloatArray(16); up[3] = 1f /* top right once upright */; val b = Turns.back(up, n, 90); assertEquals(1f, b[0], 0f) /* the sensor's top left */; assertEquals(1f, b.sum(), 0f); assertEquals(1f, Turns.back(up, n, 180)[12], 0f); assertEquals(1f, Turns.back(up, n, 270)[15], 0f) }
    @Test fun sphereLabel() { val j = byteArrayOf(-1, -40, -1, -32, 0, 4, 9, 9, -1, -37, 1); val o = Xmp.into(j, "hello"); assertEquals(-31, o[9].toInt()); assertEquals(j.size + 4 + 29 + 5, o.size); assertEquals(1, o.last().toInt()); assertTrue(Xmp.sphere(6144, 3072, 0, 0, 6144, 3072).contains("equirectangular")) }

    private fun m(vararg id: String) = id.map { Model(it, setOf(if ("live" in it) "bidiGenerateContent" else "generateContent")) }
    private val list = m("gemini-2.5-flash", "gemini-3.5-flash-lite", "gemini-3.8-flash", "gemini-3.8-flash-tts", "gemini-3.8-live", "gemini-4-live", "gemini-4-live-translate", "gemini-live-1", "gemini-live-duplex-1", "gemini-3-pro-image", "gemini-nano-banana-2.1", "gemini-3.1-flash-image", "gemini-embedding-2", "gemma-4", "gemini-3.1-pro-preview")
    @Test fun theNewestOfTheRightFamily() {
        assertEquals("gemini-3.5-flash-lite", Models.rank(list, Task.LOOK)[0]); assertEquals("gemini-3.8-flash", Models.rank(list, Task.THINK)[0]); assertEquals(listOf("gemini-live-1", "gemini-4-live", "gemini-3.8-live"), Models.rank(list, Task.LIVE)); assertEquals("gemini-nano-banana-2.1", Models.rank(list, Task.IMAGE)[0])
        assertEquals("mine", Models.rank(list, Task.LOOK, "mine")[0]); assertTrue(Models.rank(emptyList(), Task.LIVE).isNotEmpty())
    }
    @Test fun tenKeysTakeTurns() {
        var t = 0L; val r = Rota { t }; val ms = listOf("a", "b"); assertEquals(0 to "a", r.order(10, ms)[0]); r.refused(0, "a", Refusal.QUOTA); assertEquals(1 to "a", r.order(10, ms)[0])
        for (k in 1..9) r.refused(k, "a", Refusal.QUOTA); assertEquals(0 to "b", r.order(10, ms)[0]); t += 31_000; assertEquals(0 to "a", r.order(10, ms)[0])
        r.refused(3, "a", Refusal.KEY); assertTrue(r.order(10, ms).none { it.first == 3 }); for (k in 0..9) r.refused(k, "x", Refusal.KEY); assertEquals("never nobody", 1, r.order(10, ms).size)
    }
    @Test fun refusalsAreRead() { assertEquals(Refusal.QUOTA, Rota.read(429, "")); assertEquals(Refusal.KEY, Rota.read(400, "{\"reason\": \"API_KEY_INVALID\"}")); assertEquals(Refusal.MODEL, Rota.read(404, "")); assertEquals(37_000L, Rota.wait("\"retryDelay\": \"37s\"")) }
    @Test fun theCoachIsUnderstood() { val c = Coach.parse("```json\n{\"tip\": \"Baisse-toi un peu\", \"score\": 6, \"mode\": \"PORTRAIT\", \"zoom\": 2}\n```")!!; assertEquals("Baisse-toi un peu", c.text); assertEquals(Mode.PORTRAIT, c.mode); assertEquals(2f, c.zoom); assertNull(Coach.parse("no")); assertNull(Coach.parse("{\"tip\":\"\"}")); assertTrue(abs(6 - c.score!!) == 0) }
}
