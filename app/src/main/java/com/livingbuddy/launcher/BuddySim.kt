package com.livingbuddy.launcher

import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

enum class Act {
    Idle, Walk, Run, Sleep, Jump, Wave, Surprised, Dance, FoldArms, Laugh, Fall, GetUp,
    Aim, Backpack, Frozen, Fly, Stretch, Selfie, Cry, Gadget, Approach
}

enum class Choice { Walk, Idle, Sleep, Dance, Stretch, Selfie, Laugh, FoldArms, Cry, Hop, Wave, Gadget, Social }
enum class Pending { None, Rocket, Gadget }
enum class SocialKind { HighFive, Wake, Push, DanceTogether, Argue, Gift, Steal }
class Social(val kind: SocialKind, val partnerId: String)

/**
 * One buddy: body state + brain (mood, energy, cooldowns, history).
 * The scheduler scores every possible activity with mood/energy/personality, penalises recent repeats,
 * honours cooldowns and user settings, then picks the best (with noise). It is NOT a random animation player.
 */
class BuddySim(val profile: BuddyProfile) {
    var look = Look(profile.defaultHair, -1, profile.defaultAcc)
    var userScale = 1f
    var x = 0f
    var y = 0f
    var facing = 1
    var act = Act.Idle
    var timer = 1f
    var phase = Random.nextFloat() * 10f
    var mood = profile.baseMood
    var energy = 0.8f
    var dragging = false
    var curId = "ground"
    private var initialized = false

    // jumping
    private var jumpFrom = Offset.Zero
    private var jumpTo = Offset.Zero
    private var jumpT = 0f
    private var jumpH = 0.9f
    private var jumpDur = 0.65f
    var targetX = 0f

    // social / gadgets / rocket
    var social: Social? = null
    var pending = Pending.None
    var pendingGadget: Gadget? = null
    var gadget: Gadget? = null
    var gadgetT = 0f
    var done = false
    var reloading = false
    var recoilT = 0f
    var afterFallRevenge: String? = null

    // visual effect state
    var alpha = 1f
    var alphaTarget = 1f
    var scaleMul = 1f
    var scaleTarget = 1f
    var shrinkT = 0f
    var cloakT = 0f
    var superJumpT = 0f
    var holoT = 0f
    var droneT = 0f
    var sootT = 0f
    var frozenT = 0f
    var flyKind = 0          // 0 none, 1 jetpack, 2 umbrella
    var flyT = 0f
    var flyTx = 0f
    var flyTy = 0f
    var doorAt: Offset? = null
    var doorKind = 0
    var talking = false

    // brain
    private val cooldown = HashMap<String, Float>()
    private val history = ArrayDeque<Choice>()
    private var moodClock = 0f
    var moodLock = 0f
    var lastTouch = System.currentTimeMillis()
    val taps = ArrayList<Long>()

    fun sizePx(base: Float) = base * profile.heightMul * userScale * scaleMul

    fun resetToIdle() {
        social = null; pending = Pending.None; gadget = null; reloading = false; flyKind = 0
    }

    fun update(wd: BuddyWorld, dt: Float) {
        val s = wd.settings
        userScale = s.buddyScale(profile.id)
        look = s.look(profile.id)
        val sz = sizePx(wd.basePx)
        phase += dt

        for (k in cooldown.keys.toList()) cooldown[k] = (cooldown[k] ?: 0f) - dt

        alpha += (alphaTarget - alpha) * min(1f, dt * 6f)
        scaleMul += (scaleTarget - scaleMul) * min(1f, dt * 5f)
        if (cloakT > 0f) {
            cloakT -= dt
            if (cloakT <= 0f) { alphaTarget = 1f; wd.say(this, "boo"); wd.snd(Snd.Pop); act = Act.Laugh; timer = 1.5f }
        }
        if (shrinkT > 0f) { shrinkT -= dt; if (shrinkT <= 0f) scaleTarget = 1f }
        superJumpT = max(0f, superJumpT - dt)
        holoT = max(0f, holoT - dt)
        droneT = max(0f, droneT - dt)
        sootT = max(0f, sootT - dt)
        recoilT = max(0f, recoilT - dt)
        moodLock = max(0f, moodLock - dt)
        brain(wd, dt)

        if (!initialized) {
            val g = wd.ground()
            x = wd.w * (0.25f + 0.25f * wd.sims.indexOf(this).coerceAtLeast(0))
            y = g.top
            curId = "ground"
            initialized = true
            timer = 1f
        }
        curId = wd.norm(curId)
        if (dragging) return

        if (frozenT > 0f) {
            frozenT -= dt
            act = Act.Frozen
            if (frozenT <= 0f) { act = Act.Surprised; timer = 1.2f }
            return
        }

        if (act != Act.Jump && act != Act.Fly) {
            val r = wd.rectOf(curId)
            y = r.top
            val inset = if (curId == "ground") sz * 0.3f else 0f
            if (r.width > 2 * inset) x = x.coerceIn(r.left + inset, r.right - inset)
        }

        when (act) {
            Act.Jump -> {
                jumpT += dt / jumpDur
                val t = min(jumpT, 1f)
                x = jumpFrom.x + (jumpTo.x - jumpFrom.x) * t
                y = jumpFrom.y + (jumpTo.y - jumpFrom.y) * t - sz * jumpH * 4f * t * (1f - t)
                if (t >= 1f) {
                    wd.burst(x, y, 5, listOf(androidx.compose.ui.graphics.Color(0xFFCCCCCC)), wd.basePx * 0.5f, wd.basePx * 0.05f, 0.4f)
                    if (social != null) act = Act.Approach else { act = Act.Idle; timer = 0.8f }
                }
            }
            Act.Walk, Act.Run -> {
                val d = targetX - x
                if (abs(d) < 5f) { act = Act.Idle; timer = 1f + Random.nextFloat() * 2f }
                else {
                    facing = if (d > 0) 1 else -1
                    val speed = if (act == Act.Run) 2.4f else 0.8f
                    x += facing * sz * speed * dt * s.intensity.value.coerceIn(0.6f, 1.4f)
                }
            }
            Act.Fly -> flyStep(wd, dt, sz)
            Act.Backpack -> {
                timer -= dt
                if (timer <= 0f) {
                    val g = pendingGadget
                    when {
                        pending == Pending.Rocket -> wd.beginAim(this)
                        pending == Pending.Gadget && g != null -> wd.useGadget(this, g)
                        else -> { act = Act.Idle; timer = 1f }
                    }
                }
            }
            Act.Aim -> {
                if (wd.rocket?.ownerId != profile.id) { act = Act.Idle; timer = 1f }
            }
            Act.Gadget -> { gadgetT += dt; wd.updateGadget(this, dt) }
            Act.Approach -> approachStep(wd, dt, sz)
            else -> {
                timer -= dt
                if (act == Act.Sleep && timer > 0f && Random.nextFloat() < dt * 0.15f && !s.quiet.value) { /* snore bubble handled by Zzz drawing */ }
                if (timer <= 0f) timerEnded(wd)
            }
        }
    }

    private fun timerEnded(wd: BuddyWorld) {
        when (act) {
            Act.Fall -> { act = Act.GetUp; timer = 0.9f }
            Act.GetUp -> afterGetUp(wd)
            Act.Sleep -> {
                act = Act.Idle; timer = 1f
                if (energy > 0.5f && mood == Mood.Sleepy) mood = profile.baseMood
            }
            else -> {
                if (wd.rocket?.ownerId == profile.id) { act = Act.Aim; return }
                decide(wd)
            }
        }
    }

    private fun afterGetUp(wd: BuddyWorld) {
        act = Act.Idle; timer = 1f
        val revId = afterFallRevenge
        afterFallRevenge = null
        val attacker = revId?.let { wd.find(it) }
        if (attacker != null && wd.rocket == null && Random.nextFloat() < 0.45f) {
            wd.say(this, "revenge")
            mood = Mood.Angry; moodLock = 10f
            wd.startRocket(this, attacker.profile.id, retaliation = true)
        } else if (Random.nextFloat() < 0.5f) {
            mood = Mood.Angry; moodLock = 8f
            act = Act.FoldArms; timer = 2.5f
        } else {
            act = Act.Laugh; timer = 1.8f
        }
    }

    private fun flyStep(wd: BuddyWorld, dt: Float, sz: Float) {
        if (flyKind == 1) {
            flyT -= dt
            val dx = flyTx - x
            val dy = flyTy - y
            x += dx * min(1f, dt * 2f)
            y += dy * min(1f, dt * 2f)
            if (abs(dx) > 4f) facing = if (dx > 0) 1 else -1
            if (abs(dx) < sz * 0.25f && abs(dy) < sz * 0.25f) {
                flyTx = sz + Random.nextFloat() * (wd.w - 2 * sz)
                flyTy = wd.h * (0.15f + Random.nextFloat() * 0.45f)
            }
            wd.flame(this)
            if (flyT <= 0f) { flyKind = 0; wd.landFromAir(this) }
        } else {
            y += sz * 0.55f * dt
            x += kotlin.math.sin(phase * 1.5f) * sz * 0.25f * dt
            val below = wd.platformBelow(x, y)
            if (y >= below.second.top) {
                y = below.second.top; curId = below.first; flyKind = 0; act = Act.Idle; timer = 1f
            }
        }
    }

    private fun approachStep(wd: BuddyWorld, dt: Float, sz: Float) {
        timer -= dt
        val so = social
        val p = so?.let { wd.find(it.partnerId) }
        if (so == null || p == null || timer <= 0f || p.act == Act.Fly || p.act == Act.Frozen) {
            act = Act.Idle; timer = 1f; social = null
            return
        }
        if (curId != p.curId) {
            val pr = wd.rectOf(p.curId)
            startJump(wd, p.curId, Offset(p.x.coerceIn(pr.left, pr.right), pr.top), 0.9f)
            return
        }
        val d = p.x - x
        if (abs(d) < sz * 0.75f) wd.interact(this, p, so.kind)
        else { facing = if (d > 0) 1 else -1; x += facing * sz * 1.3f * dt }
    }

    // ---------------------------------------------------------------- brain

    private fun brain(wd: BuddyWorld, dt: Float) {
        energy += if (act == Act.Sleep) dt * 0.06f else -dt * 0.0025f * (0.5f + profile.traits.energy * 0.5f)
        energy = energy.coerceIn(0.02f, 1f)
        moodClock += dt
        if (moodLock <= 0f && moodClock > 14f) { moodClock = 0f; driftMood() }
        if (energy > 0.85f && mood == Mood.Sleepy) mood = profile.baseMood
    }

    private fun driftMood() {
        val ignored = System.currentTimeMillis() - lastTouch > 180_000L
        mood = when {
            energy < 0.3f -> Mood.Sleepy
            ignored && Random.nextFloat() < 0.4f -> { moodLock = 10f; Mood.Angry }
            Random.nextFloat() < 0.4f -> profile.baseMood
            else -> listOf(
                Mood.Happy, Mood.Happy, Mood.Excited, Mood.Curious, Mood.Lazy, Mood.Shy, Mood.Confused, Mood.Sad,
                if (profile.traits.mischief > 0.5f) Mood.Naughty else Mood.Curious,
                if (profile.traits.humor > 0.6f) Mood.Dramatic else Mood.Happy,
            ).random()
        }
    }

    private fun decide(wd: BuddyWorld) {
        val s = wd.settings
        val quiet = s.quiet.value
        var best = Choice.Idle
        var bestScore = -99f
        for (c in Choice.values()) {
            if ((cooldown[c.name] ?: 0f) > 0f) continue
            if (c == Choice.Social && (quiet || wd.sims.size < 2 || wd.rocket != null)) continue
            if (c == Choice.Gadget && (quiet || wd.rocket != null || s.prankFreq.value <= 0.01f)) continue
            if (c == Choice.Sleep && energy > 0.75f) continue
            var v = score(c, wd) + Random.nextFloat() * 0.5f
            v -= history.count { it == c } * 0.6f
            if (v > bestScore) { bestScore = v; best = c }
        }
        history.addLast(best)
        if (history.size > 4) history.removeFirst()
        start(best, wd)
    }

    private fun score(c: Choice, wd: BuddyWorld): Float {
        val t = profile.traits
        val s = wd.settings
        val inten = s.intensity.value
        val happy = mood == Mood.Happy || mood == Mood.Excited
        return when (c) {
            Choice.Walk -> 1.0f + (if (mood == Mood.Excited || mood == Mood.Curious) 0.5f else 0f) - (if (energy < 0.3f || mood == Mood.Lazy) 0.7f else 0f)
            Choice.Idle -> 0.9f + (if (mood == Mood.Lazy || mood == Mood.Shy) 0.6f else 0f)
            Choice.Sleep -> if (energy < 0.35f || mood == Mood.Sleepy) 3f else 0.1f
            Choice.Dance -> (0.3f + t.swagger * 0.8f + t.humor * 0.3f + (if (happy) 1f else 0f)) * inten
            Choice.Stretch -> 0.3f + (if (mood == Mood.Sleepy) 0.9f else 0f)
            Choice.Selfie -> 0.15f + t.swagger * 0.5f + (if (profile.female) 0.7f else 0f)
            Choice.Laugh -> 0.2f + t.humor + (if (happy) 0.5f else 0f)
            Choice.FoldArms -> if (mood == Mood.Angry || mood == Mood.Jealous) 3f else 0.03f
            Choice.Cry -> 0.05f + (if (mood == Mood.Sad || mood == Mood.Dramatic) 1.4f else 0f) + t.humor * 0.15f
            Choice.Hop -> (0.9f + t.curiosity * 0.7f + t.bravery * 0.5f - (if (energy < 0.3f) 0.8f else 0f)) * inten
            Choice.Wave -> 0.3f + (if (happy) 0.5f else 0f) - (if (mood == Mood.Shy) 0.3f else 0f)
            Choice.Gadget -> (0.25f + t.mischief * 0.4f) * s.prankFreq.value * inten
            Choice.Social -> (0.5f + t.mischief * 0.3f) * inten
        }
    }

    private fun start(c: Choice, wd: BuddyWorld) {
        val sz = sizePx(wd.basePx)
        val r = wd.rectOf(curId)
        val idleF = wd.settings.idleFreq.value.coerceAtLeast(0.2f)
        when (c) {
            Choice.Walk -> {
                val m = sz * 0.1f
                if (r.width > 2 * m + 20f) {
                    targetX = r.left + m + Random.nextFloat() * (r.width - 2 * m)
                    act = Act.Walk
                } else { act = Act.Idle; timer = 1.5f }
            }
            Choice.Idle -> { act = Act.Idle; timer = (1.5f + Random.nextFloat() * 2.5f) / idleF; maybeTalk(wd) }
            Choice.Sleep -> { act = Act.Sleep; timer = 7f + Random.nextFloat() * 7f }
            Choice.Dance -> { act = Act.Dance; timer = 3f + Random.nextFloat() * 2f; wd.say(this, "dance") }
            Choice.Stretch -> { act = Act.Stretch; timer = 2.2f }
            Choice.Selfie -> { act = Act.Selfie; timer = 3f; wd.say(this, "selfie") }
            Choice.Laugh -> { act = Act.Laugh; timer = 2.2f }
            Choice.FoldArms -> { act = Act.FoldArms; timer = 3f; wd.say(this, "angry") }
            Choice.Cry -> { act = Act.Cry; timer = 3f; wd.say(this, "cry") }
            Choice.Hop -> hop(wd, if (superJumpT > 0f) 2.6f else 0.9f)
            Choice.Wave -> { act = Act.Wave; timer = 1.8f }
            Choice.Gadget -> {
                cooldown[Choice.Gadget.name] = 45f / max(0.2f, wd.settings.prankFreq.value)
                wd.triggerGadget(this, null)
            }
            Choice.Social -> {
                cooldown[Choice.Social.name] = 20f
                if (!wd.startSocial(this)) { act = Act.Idle; timer = 1.5f }
            }
        }
    }

    private fun maybeTalk(wd: BuddyWorld) {
        if (wd.settings.quiet.value || Random.nextFloat() > 0.3f) return
        val kind = when (mood) {
            Mood.Sleepy -> "sleepy"
            Mood.Angry -> "angry"
            Mood.Jealous -> "jealous"
            Mood.Happy, Mood.Excited -> "happy"
            else -> "idle"
        }
        wd.say(this, kind)
    }

    // ---------------------------------------------------------------- movement helpers

    fun startJump(wd: BuddyWorld, id: String, to: Offset, hMul: Float, dur: Float = 0.65f) {
        jumpFrom = Offset(x, y); jumpTo = to; jumpT = 0f; jumpH = hMul
        jumpDur = if (hMul > 1.5f) dur * 1.4f else dur
        if (abs(to.x - x) > 4f) facing = if (to.x > x) 1 else -1
        curId = id; act = Act.Jump
        wd.snd(Snd.Jump)
    }

    fun hop(wd: BuddyWorld, hMul: Float) {
        if (act == Act.Jump || act == Act.Fly) return
        val sz = sizePx(wd.basePx)
        val r = wd.rectOf(curId)
        val others = (wd.plats + ("ground" to wd.ground()))
            .filter { it.key != curId && abs(it.value.center.x - x) < sz * 5f }
            .entries.toList()
        if (others.isNotEmpty() && Random.nextFloat() < 0.55f) {
            val e = others.random()
            startJump(wd, e.key, Offset(e.value.center.x, e.value.top), hMul)
        } else {
            val tx = (x + (Random.nextFloat() - 0.5f) * sz * 2f).coerceIn(r.left, r.right)
            startJump(wd, curId, Offset(tx, r.top), hMul)
        }
    }

    fun runAway(wd: BuddyWorld, fromX: Float) {
        val sz = sizePx(wd.basePx)
        val r = wd.rectOf(curId)
        val m = sz * 0.1f
        targetX = if (x >= fromX) r.right - m else r.left + m
        if (abs(targetX - x) < sz * 0.5f) { hop(wd, 0.9f); return }
        act = Act.Run
    }
}
