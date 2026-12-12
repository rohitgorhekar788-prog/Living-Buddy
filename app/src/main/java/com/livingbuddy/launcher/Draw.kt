package com.livingbuddy.launcher

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Everything the world contains, drawn in one pass on a transparent full-screen canvas. */
fun DrawScope.drawWorld(wd: BuddyWorld) {
    for (b in wd.sims) b.doorAt?.let { drawDoor(it, b.doorKind, b.sizePx(wd.basePx), b.phase) }
    for (b in wd.sims.sortedBy { it.y }) drawBuddy(b, wd.basePx)
    for (bm in wd.beams) {
        drawLine(bm.color.copy(alpha = min(1f, bm.ttl * 3f)), bm.a, bm.b, wd.basePx * 0.08f, StrokeCap.Round)
    }
    for (p in wd.projectiles) drawRocket(p, wd.basePx)
    for (p in wd.particles) {
        val a = (p.life / p.maxLife).coerceIn(0f, 1f)
        if (p.kind == 1) drawCircle(p.color.copy(alpha = a * 0.8f), p.size, Offset(p.x, p.y), style = Stroke(2.5f))
        else drawCircle(p.color.copy(alpha = a), p.size, Offset(p.x, p.y))
    }
    for ((id, bub) in wd.bubbles) {
        val b = wd.find(id) ?: continue
        drawBubble(b, bub, wd)
    }
}

private fun DrawScope.drawDoor(pos: Offset, kind: Int, s: Float, ph: Float) {
    if (kind == 0) {
        drawRoundRect(Color(0xFFFF80AB), Offset(pos.x - s * 0.22f, pos.y - s * 0.9f), Size(s * 0.44f, s * 0.9f), CornerRadius(s * 0.05f))
        drawRoundRect(Color(0xFFC2185B), Offset(pos.x - s * 0.22f, pos.y - s * 0.9f), Size(s * 0.44f, s * 0.9f), CornerRadius(s * 0.05f), style = Stroke(s * 0.03f))
        drawCircle(Color(0xFFFFD54F), s * 0.03f, Offset(pos.x + s * 0.13f, pos.y - s * 0.45f))
    } else {
        val pulse = 0.85f + 0.15f * sin(ph * 8f)
        drawOval(Color(0xFF29B6F6).copy(alpha = 0.8f), Offset(pos.x - s * 0.22f * pulse, pos.y - s * 0.9f), Size(s * 0.44f * pulse, s * 0.9f), style = Stroke(s * 0.06f))
        drawOval(Color(0xFFFF9800).copy(alpha = 0.6f), Offset(pos.x - s * 0.14f * pulse, pos.y - s * 0.78f), Size(s * 0.28f * pulse, s * 0.66f), style = Stroke(s * 0.04f))
    }
}

private fun DrawScope.drawRocket(p: Projectile, base: Float) {
    val ang = atan2(p.to.y - p.from.y, p.to.x - p.from.x) * 180f / PI.toFloat()
    val s = base * 0.32f
    withTransform({ rotate(ang, pivot = p.pos) }) {
        drawRoundRect(Color(0xFFE53935), Offset(p.pos.x - s / 2, p.pos.y - s * 0.16f), Size(s, s * 0.32f), CornerRadius(s * 0.15f))
        val nose = Path().apply {
            moveTo(p.pos.x + s / 2, p.pos.y - s * 0.16f)
            lineTo(p.pos.x + s * 0.8f, p.pos.y)
            lineTo(p.pos.x + s / 2, p.pos.y + s * 0.16f)
            close()
        }
        drawPath(nose, Color(0xFFFFEB3B))
        drawRect(Color(0xFF424242), Offset(p.pos.x - s / 2, p.pos.y - s * 0.26f), Size(s * 0.18f, s * 0.52f))
    }
}

private fun DrawScope.drawBubble(b: BuddySim, bub: Bubble, wd: BuddyWorld) {
    val sz = b.sizePx(wd.basePx)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.BLACK
        textSize = 13.dp.toPx()
    }
    val maxW = size.width * 0.6f
    val lines = ArrayList<String>()
    var cur = ""
    for (word in bub.text.split(" ")) {
        val test = if (cur.isEmpty()) word else "$cur $word"
        if (paint.measureText(test) > maxW && cur.isNotEmpty()) { lines.add(cur); cur = word } else cur = test
    }
    if (cur.isNotEmpty()) lines.add(cur)
    val lh = paint.textSize * 1.25f
    val pad = 8.dp.toPx()
    val bw = (lines.maxOfOrNull { paint.measureText(it) } ?: 0f) + pad * 2
    val bh = lines.size * lh + pad
    val left = (b.x - bw / 2).coerceIn(4f, size.width - bw - 4f)
    val top = (b.y - sz * 1.05f - bh - 6.dp.toPx()).coerceAtLeast(4f)
    val a = min(1f, bub.ttl * 2f)
    drawRoundRect(Color.White.copy(alpha = 0.95f * a), Offset(left, top), Size(bw, bh), CornerRadius(pad * 1.2f))
    val tail = Path().apply {
        moveTo(b.x - 6.dp.toPx(), top + bh)
        lineTo(b.x, top + bh + 7.dp.toPx())
        lineTo(b.x + 6.dp.toPx(), top + bh)
        close()
    }
    drawPath(tail, Color.White.copy(alpha = 0.95f * a))
    paint.alpha = (255 * a).toInt()
    lines.forEachIndexed { i, l -> drawContext.canvas.nativeCanvas.drawText(l, left + pad, top + pad * 0.5f + lh * (i + 0.85f), paint) }
}

/**
 * Procedural placeholder human (head, face, eyebrows, ears, hair, torso, arms, legs, shoes, backpack,
 * accessories, expressions). This is replaced by the real rigged 3D model when Unity is integrated.
 */
fun DrawScope.drawBuddy(b: BuddySim, base: Float) {
    val s = b.sizePx(base)
    val p = b.profile
    val a = b.alpha.coerceIn(0f, 1f)
    if (a < 0.02f) return
    fun Color.al() = copy(alpha = alpha * a)

    val wm = p.widthMul
    val cx = s * 0.4f
    val act = b.act
    val ph = b.phase
    val sleeping = act == Act.Sleep
    val lying = act == Act.Fall
    val mood = b.mood
    val swing = when (act) {
        Act.Walk -> sin(ph * 10f) * s * 0.08f
        Act.Run -> sin(ph * 16f) * s * 0.13f
        else -> 0f
    }
    val bobY = when (act) {
        Act.Dance -> -abs(sin(ph * 8f)) * s * 0.04f
        Act.Laugh -> sin(ph * 25f) * s * 0.012f
        else -> sin(ph * 2f) * s * 0.008f
    }
    val shirtC = (if (b.look.shirt in Palette.shirts.indices) Palette.shirts[b.look.shirt] else p.shirt).al()
    val skin = p.skin.al()
    val hairC = p.hair.al()
    val pants = p.pants.al()
    val stroke = s * 0.055f
    val feetY = s * 0.97f
    val recoil = s * 0.05f * (b.recoilT / 0.3f)

    withTransform({
        translate(b.x - cx, b.y - feetY)
        scale(b.facing.toFloat(), 1f, pivot = Offset(cx, s / 2))
        if (sleeping) rotate(80f, pivot = Offset(cx, feetY))
        if (lying) rotate(88f, pivot = Offset(cx, feetY))
    }) {
        val bwid = s * 0.24f * wm

        // backpack (+ jetpack tanks)
        drawRoundRect(Color(0xFF8D6E63).al(), Offset(cx - bwid / 2 - s * 0.09f, s * 0.36f + bobY), Size(s * 0.12f, s * 0.24f), CornerRadius(s * 0.03f))
        if (b.flyKind == 1) {
            drawRoundRect(Color(0xFF90A4AE).al(), Offset(cx - bwid / 2 - s * 0.14f, s * 0.34f + bobY), Size(s * 0.07f, s * 0.3f), CornerRadius(s * 0.03f))
        }

        // legs + shoes
        val hipY = s * 0.64f + bobY
        val lx = cx - s * 0.05f * wm
        val rx = cx + s * 0.05f * wm
        drawLine(pants, Offset(lx, hipY), Offset(lx + swing, feetY), stroke, StrokeCap.Round)
        drawLine(pants, Offset(rx, hipY), Offset(rx - swing, feetY), stroke, StrokeCap.Round)
        drawCircle(Color(0xFF212121).al(), stroke * 0.65f, Offset(lx + swing + s * 0.02f, feetY))
        drawCircle(Color(0xFF212121).al(), stroke * 0.65f, Offset(rx - swing + s * 0.02f, feetY))

        // torso
        drawRoundRect(shirtC, Offset(cx - bwid / 2, s * 0.34f + bobY), Size(bwid, s * 0.32f), CornerRadius(s * 0.06f))

        // arm targets
        var lh = Offset(cx - bwid / 2 - s * 0.05f - swing * 0.3f, s * 0.58f)
        var rh = Offset(cx + bwid / 2 + s * 0.05f + swing * 0.3f, s * 0.58f)
        val g = b.gadget
        when (act) {
            Act.Wave -> rh = Offset(cx + s * 0.2f + sin(ph * 12f) * s * 0.04f, s * 0.14f)
            Act.Dance -> {
                lh = Offset(cx - s * 0.2f, s * 0.2f + sin(ph * 9f) * s * 0.05f)
                rh = Offset(cx + s * 0.2f, s * 0.2f - sin(ph * 9f) * s * 0.05f)
            }
            Act.Surprised -> { lh = Offset(cx - s * 0.22f, s * 0.3f); rh = Offset(cx + s * 0.22f, s * 0.3f) }
            Act.FoldArms -> { lh = Offset(cx + s * 0.07f, s * 0.5f); rh = Offset(cx - s * 0.07f, s * 0.5f) }
            Act.Laugh -> { lh = Offset(cx - s * 0.05f, s * 0.54f); rh = Offset(cx + s * 0.05f, s * 0.54f) }
            Act.Stretch -> { lh = Offset(cx - s * 0.12f, s * 0.04f); rh = Offset(cx + s * 0.12f, s * 0.04f) }
            Act.Selfie -> rh = Offset(cx + s * 0.22f, s * 0.22f)
            Act.Cry -> { lh = Offset(cx - s * 0.08f, s * 0.22f); rh = Offset(cx + s * 0.08f, s * 0.22f) }
            Act.Fall, Act.GetUp -> {
                lh = Offset(cx - s * 0.2f, s * 0.45f + sin(ph * 14f) * s * 0.05f)
                rh = Offset(cx + s * 0.2f, s * 0.45f - sin(ph * 14f) * s * 0.05f)
            }
            Act.Backpack -> rh = Offset(cx - s * 0.22f, s * 0.42f)
            Act.Aim -> {
                val down = if (b.reloading) s * 0.12f else 0f
                lh = Offset(cx + s * 0.3f - recoil, s * 0.45f + down)
                rh = Offset(cx + s * 0.14f - recoil, s * 0.47f + down)
            }
            Act.Fly -> {
                lh = Offset(cx - s * 0.2f, s * 0.3f)
                rh = if (b.flyKind == 2) Offset(cx + s * 0.05f, s * 0.05f) else Offset(cx + s * 0.2f, s * 0.3f)
            }
            Act.Gadget -> when (g) {
                Gadget.GiantHammer -> {
                    val sw = sin((b.gadgetT / 1.9f) * PI.toFloat() * 1.2f)
                    rh = Offset(cx + s * 0.22f, s * 0.3f + sw * s * 0.22f)
                    lh = Offset(cx + s * 0.16f, s * 0.34f + sw * s * 0.2f)
                }
                Gadget.LaserBlaster, Gadget.FreezeRay, Gadget.ShrinkRay, Gadget.BubbleGun -> {
                    lh = Offset(cx + s * 0.26f, s * 0.46f); rh = Offset(cx + s * 0.14f, s * 0.47f)
                }
                Gadget.BambooComputer -> {
                    lh = Offset(cx - s * 0.12f, s * 0.5f + sin(ph * 20f) * s * 0.01f)
                    rh = Offset(cx + s * 0.12f, s * 0.5f - sin(ph * 20f) * s * 0.01f)
                }
                Gadget.MiniDrone -> { lh = Offset(cx - s * 0.12f, s * 0.32f); rh = Offset(cx + s * 0.12f, s * 0.32f) }
                else -> rh = Offset(cx + s * 0.22f, s * 0.46f)
            }
            else -> {}
        }
        val sh = s * 0.37f + bobY
        drawLine(shirtC, Offset(cx - bwid / 2, sh), lh, stroke * 0.85f, StrokeCap.Round)
        drawLine(shirtC, Offset(cx + bwid / 2, sh), rh, stroke * 0.85f, StrokeCap.Round)

        // held props
        if (act == Act.Aim) {
            val l = Offset(rh.x - s * 0.14f, rh.y - s * 0.05f)
            drawRoundRect(Color(0xFF3D5A40).al(), l, Size(s * 0.6f, s * 0.1f), CornerRadius(s * 0.03f))
            drawRoundRect(Color(0xFFBDBDBD).al(), Offset(l.x + s * 0.55f, l.y - s * 0.01f), Size(s * 0.08f, s * 0.12f), CornerRadius(s * 0.02f))
            drawRect(Color(0xFF212121).al(), Offset(l.x + s * 0.18f, l.y + s * 0.1f), Size(s * 0.04f, s * 0.07f))
        }
        if (act == Act.Selfie) {
            drawRoundRect(Color(0xFF263238).al(), Offset(rh.x - s * 0.03f, rh.y - s * 0.09f), Size(s * 0.06f, s * 0.11f), CornerRadius(s * 0.01f))
        }
        if (act == Act.Gadget && g != null) {
            when (g) {
                Gadget.GiantHammer -> {
                    drawLine(Color(0xFF6D4C41).al(), rh, Offset(rh.x + s * 0.02f, rh.y - s * 0.38f), stroke * 0.6f, StrokeCap.Round)
                    drawRoundRect(Color(0xFF9E9E9E).al(), Offset(rh.x - s * 0.14f, rh.y - s * 0.5f), Size(s * 0.3f, s * 0.16f), CornerRadius(s * 0.02f))
                }
                Gadget.LaserBlaster -> drawRoundRect(Color(0xFFFF1744).al(), Offset(rh.x - s * 0.04f, rh.y - s * 0.04f), Size(s * 0.24f, s * 0.07f), CornerRadius(s * 0.02f))
                Gadget.FreezeRay -> drawRoundRect(Color(0xFF4FC3F7).al(), Offset(rh.x - s * 0.04f, rh.y - s * 0.04f), Size(s * 0.24f, s * 0.07f), CornerRadius(s * 0.02f))
                Gadget.ShrinkRay -> drawRoundRect(Color(0xFFAB47BC).al(), Offset(rh.x - s * 0.04f, rh.y - s * 0.04f), Size(s * 0.24f, s * 0.07f), CornerRadius(s * 0.02f))
                Gadget.BubbleGun -> drawRoundRect(Color(0xFFF48FB1).al(), Offset(rh.x - s * 0.04f, rh.y - s * 0.04f), Size(s * 0.2f, s * 0.08f), CornerRadius(s * 0.03f))
                else -> {}
            }
        }

        // hands
        drawCircle(skin, stroke * 0.55f, lh)
        drawCircle(skin, stroke * 0.55f, rh)

        // head
        val hy = s * 0.2f + bobY
        val r = s * 0.14f * (0.95f + 0.1f * wm)
        if (b.look.hair == 2) drawRoundRect(hairC, Offset(cx - r * 1.05f, hy - r * 0.3f), Size(r * 2.1f, r * 2.2f), CornerRadius(r * 0.7f))
        drawCircle(skin, r, Offset(cx, hy))
        drawCircle(skin, r * 0.2f, Offset(cx - r, hy + r * 0.1f))
        drawCircle(skin, r * 0.2f, Offset(cx + r, hy + r * 0.1f))
        drawCircle(skin, r * 0.12f, Offset(cx + r * 0.05f, hy + r * 0.25f)) // nose
        drawArc(hairC, 180f, 180f, true, Offset(cx - r, hy - r), Size(2 * r, 2 * r))
        when (b.look.hair) {
            1 -> {
                val sp = Path()
                for (i in -1..1) {
                    val bx = cx + i * r * 0.6f
                    sp.moveTo(bx - r * 0.3f, hy - r * 0.8f)
                    sp.lineTo(bx, hy - r * 1.5f)
                    sp.lineTo(bx + r * 0.3f, hy - r * 0.8f)
                    sp.close()
                }
                drawPath(sp, hairC)
            }
            3 -> drawCircle(hairC, r * 0.32f, Offset(cx - r * 0.1f, hy - r * 1.15f))
        }

        // expression
        val eyeY = hy + r * 0.05f
        val tilt = when {
            act == Act.FoldArms || mood == Mood.Angry -> 1f
            act == Act.Cry || mood == Mood.Sad -> -1f
            else -> 0f
        }
        val raise = if (act == Act.Surprised) r * 0.15f else 0f
        val bc = hairC
        drawLine(bc, Offset(cx - r * 0.75f, eyeY - r * 0.42f - tilt * r * 0.1f - raise), Offset(cx - r * 0.25f, eyeY - r * 0.42f + tilt * r * 0.14f - raise), r * 0.07f, StrokeCap.Round)
        drawLine(bc, Offset(cx + r * 0.25f, eyeY - r * 0.42f + tilt * r * 0.14f - raise), Offset(cx + r * 0.75f, eyeY - r * 0.42f - tilt * r * 0.1f - raise), r * 0.07f, StrokeCap.Round)
        val eyeClosed = sleeping
        if (eyeClosed) {
            drawLine(Color.Black.al(), Offset(cx - r * 0.6f, eyeY), Offset(cx - r * 0.25f, eyeY), r * 0.06f)
            drawLine(Color.Black.al(), Offset(cx + r * 0.25f, eyeY), Offset(cx + r * 0.6f, eyeY), r * 0.06f)
        } else {
            val blink = if ((ph % 4f) < 0.12f) 0.15f else 1f
            val er = r * (if (act == Act.Surprised) 0.24f else 0.19f)
            val look = sin(ph * 0.7f) * r * 0.05f
            for (ex in listOf(cx - r * 0.42f, cx + r * 0.42f)) {
                drawOval(Color.White.al(), Offset(ex - er, eyeY - er * blink), Size(er * 2, er * 2 * blink))
                drawOval(Color.Black.al(), Offset(ex - er * 0.5f + look, eyeY - er * 0.5f * blink), Size(er, er * blink))
            }
        }
        if (act == Act.Cry) {
            val ty = eyeY + r * 0.2f + (ph * 30f) % (r * 0.8f)
            drawCircle(Color(0xFF4FC3F7).al(), r * 0.07f, Offset(cx - r * 0.42f, ty))
            drawCircle(Color(0xFF4FC3F7).al(), r * 0.07f, Offset(cx + r * 0.42f, ty))
        }
        val my = hy + r * 0.55f
        val mc = Color(0xFF7A2E2E).al()
        val talkOpen = if (b.talking) abs(sin(ph * 14f)) else 0f
        when {
            act == Act.Surprised -> drawOval(mc, Offset(cx - r * 0.12f, my - r * 0.14f), Size(r * 0.24f, r * 0.32f))
            act == Act.Laugh || act == Act.Dance -> drawArc(mc, 0f, 180f, true, Offset(cx - r * 0.35f, my - r * 0.25f), Size(r * 0.7f, r * 0.55f))
            act == Act.Cry || mood == Mood.Sad || mood == Mood.Angry || act == Act.FoldArms ->
                drawArc(mc, 200f, 140f, false, Offset(cx - r * 0.3f, my), Size(r * 0.6f, r * 0.4f), style = Stroke(r * 0.07f))
            b.talking -> drawOval(mc, Offset(cx - r * 0.15f, my - r * 0.1f), Size(r * 0.3f, r * (0.1f + 0.3f * talkOpen)))
            sleeping -> drawLine(mc, Offset(cx - r * 0.15f, my), Offset(cx + r * 0.15f, my), r * 0.06f)
            else -> drawArc(mc, 20f, 140f, false, Offset(cx - r * 0.3f, my - r * 0.2f), Size(r * 0.6f, r * 0.4f), style = Stroke(r * 0.07f))
        }

        // accessories
        when (b.look.accessory) {
            1 -> {
                drawArc(shirtC, 180f, 180f, true, Offset(cx - r * 1.05f, hy - r * 1.05f), Size(r * 2.1f, r * 2.0f))
                drawRoundRect(shirtC, Offset(cx + r * 0.1f, hy - r * 0.2f), Size(r * 1.1f, r * 0.2f), CornerRadius(r * 0.1f))
            }
            2 -> {
                val gc = Color(0xFF111111).al()
                drawCircle(gc, r * 0.3f, Offset(cx - r * 0.42f, eyeY), style = Stroke(r * 0.07f))
                drawCircle(gc, r * 0.3f, Offset(cx + r * 0.42f, eyeY), style = Stroke(r * 0.07f))
                drawLine(gc, Offset(cx - r * 0.12f, eyeY), Offset(cx + r * 0.12f, eyeY), r * 0.06f)
            }
            3 -> drawLine(Color(0xFFE53935).al(), Offset(cx - r, hy - r * 0.38f), Offset(cx + r, hy - r * 0.38f), r * 0.2f)
        }

        // effects on the body
        if (b.sootT > 0f) {
            val sa = min(1f, b.sootT / 2f) * 0.6f * a
            drawCircle(Color(0xFF212121).copy(alpha = sa), r, Offset(cx, hy))
            drawRoundRect(Color(0xFF212121).copy(alpha = sa), Offset(cx - bwid / 2, s * 0.34f + bobY), Size(bwid, s * 0.32f), CornerRadius(s * 0.06f))
        }
        if (act == Act.Frozen) {
            drawRoundRect(Color(0xFF81D4FA).copy(alpha = 0.5f * a), Offset(cx - s * 0.22f, s * 0.04f), Size(s * 0.44f, s * 0.95f), CornerRadius(s * 0.06f))
            drawRoundRect(Color.White.copy(alpha = 0.8f * a), Offset(cx - s * 0.22f, s * 0.04f), Size(s * 0.44f, s * 0.95f), CornerRadius(s * 0.06f), style = Stroke(s * 0.015f))
        }
    }

    // screen-space extras (not flipped / rotated)
    if (sleeping) {
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE; textSize = s * 0.16f
        }
        val dy = (ph * 20f) % 24f
        drawContext.canvas.nativeCanvas.drawText("Zzz", b.x + s * 0.1f, b.y - s * 0.55f - dy, paint)
    }
    if (b.flyKind == 2) {
        drawArc(Color(0xFFE53935).al(), 180f, 180f, true, Offset(b.x - s * 0.38f, b.y - s * 1.35f), Size(s * 0.76f, s * 0.5f))
        drawLine(Color(0xFF5D4037).al(), Offset(b.x, b.y - s * 1.1f), Offset(b.x, b.y - s * 0.85f), s * 0.02f)
    }
    if (b.holoT > 0f) {
        val hx = b.x + b.facing * s * 0.55f
        val hy2 = b.y - s * 0.95f
        drawRoundRect(Color(0xFF00E5FF).copy(alpha = 0.25f * a), Offset(hx - s * 0.28f, hy2 - s * 0.2f), Size(s * 0.56f, s * 0.4f), CornerRadius(s * 0.03f))
        drawRoundRect(Color(0xFF00E5FF).copy(alpha = 0.9f * a), Offset(hx - s * 0.28f, hy2 - s * 0.2f), Size(s * 0.56f, s * 0.4f), CornerRadius(s * 0.03f), style = Stroke(s * 0.012f))
        for (i in 0..3) {
            val wv = (0.3f + 0.6f * abs(sin(ph * 3f + i))) * s * 0.4f
            drawLine(Color(0xFF00E5FF).copy(alpha = 0.8f * a), Offset(hx - s * 0.22f, hy2 - s * 0.13f + i * s * 0.08f), Offset(hx - s * 0.22f + wv, hy2 - s * 0.13f + i * s * 0.08f), s * 0.012f)
        }
    }
    if (b.droneT > 0f) {
        val dx = b.x + cos(ph * 1.5f) * s * 0.8f
        val dy = b.y - s * 1.3f + sin(ph * 3f) * s * 0.05f
        drawCircle(Color(0xFF455A64).al(), s * 0.06f, Offset(dx, dy))
        val rot = sin(ph * 40f) * s * 0.1f
        drawLine(Color(0xFF90A4AE).al(), Offset(dx - s * 0.12f - rot * 0.2f, dy - s * 0.04f), Offset(dx + s * 0.12f + rot * 0.2f, dy - s * 0.04f), s * 0.015f)
        drawCircle(Color(0xFFFF1744).al(), s * 0.015f, Offset(dx, dy))
    }
}
