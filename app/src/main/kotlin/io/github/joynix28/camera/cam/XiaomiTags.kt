// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.cam

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest

/**
 * Switches of Xiaomi's camera driver that make sense for one photo or one film. Their names and types were read
 * in Xiaomi's own camera app, see docs/XIAOMI.md. None is documented: each is offered only when the driver says
 * it knows it, is off until asked for, and is given up at the first refusal.
 */
internal object XiaomiTags {
    enum class Type { BOOL, BYTE, INT }
    data class Tag(val name: String, val type: Type, val still: Boolean, val session: Boolean = false)

    val known = listOf(
        Tag("xiaomi.mfnr.enabled", Type.BOOL, true), Tag("xiaomi.superResolution.enabled", Type.BOOL, true), Tag("xiaomi.hdr.enabled", Type.BOOL, true),
        Tag("xiaomi.supernight.enabled", Type.BOOL, true), Tag("xiaomi.depurple.enabled", Type.BYTE, true), Tag("xiaomi.remosaic.enabled", Type.BOOL, true),
        Tag("xiaomi.colorenhancement.enabled", Type.BOOL, false), Tag("xiaomi.asd.enabled", Type.BOOL, false), Tag("xiaomi.ai.asd.enabled", Type.BOOL, false),
        Tag("xiaomi.smoothTransition.enabled", Type.BOOL, false), Tag("xiaomi.MacroMode.enabled", Type.BOOL, false), Tag("com.xiaomi.closeFocus.enable", Type.INT, false),
        Tag("com.xiaomi.supermoon.enabled", Type.BOOL, true), Tag("com.xiaomi.mivi2.miui3rd", Type.BOOL, true),
        Tag("com.xiaomi.sessionParams.enableVideoSuperEis", Type.BOOL, false, true), Tag("com.xiaomi.sessionparams.EnableVideoHDR", Type.INT, false, true),
        Tag("com.xiaomi.sessionparams.videoMacro.enabled", Type.BOOL, false, true), Tag("xiaomi.pro.video.log.enabled", Type.BOOL, false, true),
        Tag("xiaomi.pro.video.movie.enabled", Type.BOOL, false, true), Tag("xiaomi.video.cinelook.enabled", Type.BOOL, false, true),
        Tag("org.codeaurora.qcamera3.sessionParameters.EnableMFHDR", Type.INT, false, true), Tag("org.codeaurora.qcamera3.sessionParameters.EnableInsensorZoom", Type.INT, false, true),
    )

    fun here(c: Cam) = known.filter { it.name in c.keys || it.name in c.sessionKeys }

    /** @return the names that were refused */
    fun put(b: CaptureRequest.Builder, c: Cam, on: Set<String>, still: Boolean): List<String> = here(c).filter { it.name in on && (still || !it.still) }.filter { t ->
        runCatching { when (t.type) {
            Type.BOOL -> b.set(CaptureRequest.Key(t.name, Boolean::class.javaObjectType), true)
            Type.BYTE -> b.set(CaptureRequest.Key(t.name, Byte::class.javaObjectType), 1.toByte())
            Type.INT -> b.set(CaptureRequest.Key(t.name, Int::class.javaObjectType), 1)
        } }.isFailure
    }.map { it.name }

    /** What Xiaomi uses this camera for. */
    fun roles(c: CameraCharacteristics): List<Int> {
        val many = runCatching { c.get(CameraCharacteristics.Key("com.xiaomi.cameraid.role.cameraIds", IntArray::class.java))?.toList() }.getOrNull()
        return many ?: runCatching { c.get(CameraCharacteristics.Key("com.xiaomi.cameraid.role.cameraId", Int::class.javaObjectType))?.let { listOf(it) } }.getOrNull() ?: emptyList()
    }
}
