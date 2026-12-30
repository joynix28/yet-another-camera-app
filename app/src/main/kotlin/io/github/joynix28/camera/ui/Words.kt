// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.ui

import io.github.joynix28.camera.R
import io.github.joynix28.camera.ai.AiProblem
import io.github.joynix28.camera.cam.Trouble
import io.github.joynix28.camera.core.Mode
import io.github.joynix28.camera.core.Tip

/** Name, picture and one sentence for each mode. */
val Mode.title: Int get() = when (this) { Mode.AUTO -> R.string.m_auto; Mode.PORTRAIT -> R.string.m_portrait; Mode.NIGHT -> R.string.m_night; Mode.VIDEO -> R.string.m_video; Mode.CINEMA -> R.string.m_cinema; Mode.DUO -> R.string.m_duo; Mode.SPHERE -> R.string.m_sphere; Mode.PANORAMA -> R.string.m_panorama; Mode.TRAILS -> R.string.m_trails; Mode.SLOW -> R.string.m_slow; Mode.LAPSE -> R.string.m_lapse; Mode.SCAN -> R.string.m_scan; Mode.MACRO -> R.string.m_macro; Mode.HIRES -> R.string.m_hires; Mode.PRO -> R.string.m_pro }
val Mode.about: Int get() = when (this) { Mode.AUTO -> R.string.h_auto; Mode.PORTRAIT -> R.string.h_portrait; Mode.NIGHT -> R.string.h_night; Mode.VIDEO -> R.string.h_video; Mode.CINEMA -> R.string.h_cinema; Mode.DUO -> R.string.h_duo; Mode.SPHERE -> R.string.h_sphere; Mode.PANORAMA -> R.string.h_panorama; Mode.TRAILS -> R.string.h_trails; Mode.SLOW -> R.string.h_slow; Mode.LAPSE -> R.string.h_lapse; Mode.SCAN -> R.string.h_scan; Mode.MACRO -> R.string.h_macro; Mode.HIRES -> R.string.h_hires; Mode.PRO -> R.string.h_pro }
val Mode.icon: Int get() = when (this) { Mode.AUTO -> R.drawable.ic_mode_auto; Mode.PORTRAIT -> R.drawable.ic_mode_portrait; Mode.NIGHT -> R.drawable.ic_mode_night; Mode.VIDEO -> R.drawable.ic_mode_video; Mode.CINEMA -> R.drawable.ic_mode_cinema; Mode.DUO -> R.drawable.ic_mode_duo; Mode.SPHERE -> R.drawable.ic_mode_sphere; Mode.PANORAMA -> R.drawable.ic_mode_panorama; Mode.TRAILS -> R.drawable.ic_mode_trails; Mode.SLOW -> R.drawable.ic_mode_slow; Mode.LAPSE -> R.drawable.ic_mode_lapse; Mode.SCAN -> R.drawable.ic_mode_scan; Mode.MACRO -> R.drawable.ic_mode_macro; Mode.HIRES -> R.drawable.ic_mode_hires; Mode.PRO -> R.drawable.ic_mode_pro }
val Tip.words: Int get() = when (this) { Tip.COVERED -> R.string.t_covered; Tip.DARK -> R.string.t_dark; Tip.CROOKED -> R.string.t_crooked; Tip.SHAKY -> R.string.t_shaky; Tip.FACE_CUT -> R.string.t_cut; Tip.STEP_CLOSER -> R.string.t_closer; Tip.ZOOM_LESS -> R.string.t_zoom; Tip.TOO_NEAR -> R.string.t_near; Tip.FACE_PORTRAIT -> R.string.t_portrait; Tip.WIPE -> R.string.t_wipe }
val Trouble.words: Int get() = when (this) { Trouble.HIDDEN -> R.string.e_hidden; Trouble.EFFECTS -> R.string.e_effects; Trouble.MAKER -> R.string.e_maker; Trouble.NO_CAMERA -> R.string.e_none; Trouble.BUSY -> R.string.e_busy; Trouble.SESSION -> R.string.e_session; Trouble.SAVE -> R.string.e_save; Trouble.FILM -> R.string.e_film; Trouble.MEMORY -> R.string.e_memory; Trouble.NOBODY -> R.string.e_nobody }
val AiProblem.words: Int get() = when (this) { AiProblem.NO_KEY -> R.string.a_no_key; AiProblem.NO_NET -> R.string.a_no_net; AiProblem.BAD_KEYS -> R.string.a_bad_keys; AiProblem.QUOTA -> R.string.a_quota; AiProblem.PAID -> R.string.a_paid; AiProblem.REFUSED -> R.string.a_refused; AiProblem.FAILED -> R.string.a_failed }
