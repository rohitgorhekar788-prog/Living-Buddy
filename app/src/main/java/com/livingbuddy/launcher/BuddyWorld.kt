package com.livingbuddy.launcher

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

class Bubble(val text: String, var ttl: Float)
enum class Outcome { Hit, Dodge, Catch }

class Projectile(
    val from: Offset, val to: Offset, val eta: Float,
    val ownerId: String, val targetId: String?, val outcome: Outcome,
) {
    var t = 0f
    var reacted = false
    var pos = from
}

class Particle(
    var x: Float, var y: Float, var vx: Float, var vy: Float,
    var life: Float, val maxLife: Float, val color: Color, val size: Float,
    val kind: Int = 0, val grav: Float = 0f,
)

class Beam(val a: Offset, val b: Offset, val color: Color, var ttl: Float)

class RocketSession(val ownerId: String, var targetId: String?, var continuous: Boolean, val retaliation: Boolean) {
    var shots = 0
    var stage = 0          // 1 aim, 2 reload, 3 overheated, 4 waiting for Fire button
    var timer = 0f
}

/**
 * The shared world: platforms (ground, dock, app icons), all active buddies, projectiles, particles,
 * dialogue bubbles, relationships, rocket mode and gadget effects.
 */
class BuddyWorld(val settings: BuddySettings) {
    var tick by mutableLongStateOf(0L)
    val sims = mutableStateListOf<BuddySim>()
    var rocket by mutableStateOf<RocketSession?>(null)

    private val relations = HashMap<String, Relation>()
    val bubbles = HashMap<String, Bubble>()
    val projectiles = ArrayList<Projectile>()
    val particles = ArrayList<Particle>()
    val beams = ArrayList<Beam>()

    var plats: Map<String, Rect> = emptyMap()
    var w = 1080f
    var h = 1920f
    var basePx = 300f

    var onSpeak: ((BuddySim, String) -> Unit)? = null
    var onSound: ((Snd) -> Unit)? = null

    // ------------------------------------------------------------ lookup helpers
    fun ground() = Rect(0f, h * 0.97f, w, h * 0.97f + 1f)
    fun rectOf(id: String): Rect = if (id == "ground") ground() else plats[id] ?: ground()
    fun norm(id: String) = if (id == "ground" || plats.containsKey(id)) id else "ground"
    fun find(id: String) = sims.firstOrNull { it.profile.id == id }
    fun others(b: BuddySim) = sims.filter { it !== b }

    fun relation(a: String, b: String): Relation {
        val key = if (a < b) "$a|$b" else "$b|$a"
        return relations.getOrPut(key) { Buddies.initialRelation(a, b) }
    }

    fun platformBelow(x: Float, y: Float): Pair<String, Rect> {
        var best: Pair<String, Rect> = "ground" to ground()
        for ((id, r) in plats) {
            if (x >= r.left && x <= r.right && r.top >= y - 4f && r.top < best.second.top) best = id to r
        }
        return best
    }

    fun syncActive(ids: List<String>) {
        sims.removeAll { it.profile.id !in ids }
        for (id in ids) if (find(id) == null) Buddies.byId(id)?.let { sims.add(BuddySim(it)) }
        val r = rocket
        if (r != null && find(r.ownerId) == null) rocket = null
    }

    // ------------------------------------------------------------ speech & sound
    fun say(b: BuddySim, kind: String, speak: Boolean = true) = sayText(b, Lines.get(kind, settings.lang()), speak)

    fun sayText(b: BuddySim, text: String, speak: Boolean = true) {
        if (text.isBlank()) return
        bubbles[b.profile.id] = Bubble(text, 3.2f + text.length * 0.035f)
        if (speak && !settings.quiet.value) onSpeak?.invoke(b, text)
    }

    fun snd(s: Snd) { if (!settings.quiet.value) onSound?.invoke(s) }

    // ------------------------------------------------------------ particles
    fun burst(
        x: Float, y: Float, n: Int, colors: List<Color>, speed: Float, size: Float,
        life: Float = 0.8f, grav: Float = 0f, kind: Int = 0,
    ) {
        repeat(n) {
            val a = Random.nextFloat() * 6.2832f
            val s = speed * (0.3f + Random.nextFloat())
            particles.add(
                Particle(x, y, cos(a) * s, sin(a) * s, life * (0.6f + Random.nextFloat() * 0.6f), life, colors.random(), size * (0.6f + Random.nextFloat() * 0.8f), kind, grav)
            )
        }
        while (particles.size > 400) particles.removeAt(0)
    }

    fun poof(x: Float, y: Float) =
        burst(x, y - basePx * 0.4f, 16, listOf(Color(0xFFEEEEEE), Color(0xFFBDBDBD), Color(0xFFFFF59D)), basePx * 1.5f, basePx * 0.09f, 0.7f)

    fun explode(x: Float, y: Float) {
        snd(Snd.Boom)
        burst(x, y, 22, listOf(Color(0xFFFF9800), Color(0xFFFFEB3B), Color(0xFFFF5722)), basePx * 3.2f, basePx * 0.09f, 0.7f)
        burst(x, y, 14, listOf(Color(0xFF555555), Color(0xFF777777), Color(0xFF999999)), basePx * 1.6f, basePx * 0.14f, 1.3f, -basePx * 0.4f)
    }

    fun flame(b: BuddySim) {
        val sz = b.sizePx(basePx)
        if (Random.nextFloat() < 0.8f) {
            particles.add(
                Particle(
                    b.x - b.facing * sz * 0.22f, b.y - sz * 0.4f, (Random.nextFloat() - 0.5f) * 30f, sz * 1.2f,
                    0.4f, 0.4f, listOf(Color(0xFFFFEB3B), Color(0xFFFF9800), Color(0xFFFF5722)).random(), sz * 0.06f,
                )
            )
        }
    }

    // ------------------------------------------------------------ frame update
    fun update(rawDt: Float) {
        val dt = rawDt * settings.animSpeed.value
        for (b in sims) b.update(this, dt)
        updateRocket(dt)
        updateProjectiles(dt)
        for (p in particles) { p.life -= dt; p.x += p.vx * dt; p.y += p.vy * dt; p.vy += p.grav * dt }
        particles.removeAll { it.life <= 0f }
        for (bm in beams) bm.ttl -= dt
        beams.removeAll { it.ttl <= 0f }
        val iter = bubbles.entries.iterator()
        while (iter.hasNext()) { val e = iter.next(); e.value.ttl -= dt; if (e.value.ttl <= 0f) iter.remove() }
        tick++
    }

    fun landFromAir(b: BuddySim) {
        val below = platformBelow(b.x, b.y)
        val r = below.second
        b.startJump(this, below.first, Offset(b.x.coerceIn(r.left, r.right), r.top), 0f, 0.5f)
    }

    // ------------------------------------------------------------ rocket launcher
    fun startRocket(owner: BuddySim, targetId: String? = null, retaliation: Boolean = false) {
        if (rocket != null && !retaliation) stopRocket()
        if (rocket != null) return
        rocket = RocketSession(owner.profile.id, targetId, settings.rocketContinuous.value, retaliation)
        owner.resetToIdle()
        owner.act = Act.Backpack
        owner.timer = 1.1f
        owner.pending = Pending.Rocket
        say(owner, "backpack")
    }

    fun stopRocket() {
        val s = rocket ?: return
        find(s.ownerId)?.let { if (it.act == Act.Aim || it.act == Act.Backpack) { it.act = Act.Idle; it.timer = 1f; it.reloading = false } }
        rocket = null
    }

    fun beginAim(b: BuddySim) {
        val s = rocket ?: run { b.act = Act.Idle; return }
        b.act = Act.Aim
        b.pending = Pending.None
        b.reloading = false
        s.stage = 1
        s.timer = 0.9f
        say(b, "rocket_pick")
    }

    private fun updateRocket(dt: Float) {
        val s = rocket ?: return
        val b = find(s.ownerId) ?: run { rocket = null; return }
        when (s.stage) {
            1 -> {
                s.timer -= dt
                if (s.timer <= 0f) {
                    if (s.continuous || s.retaliation) fire(b, s) else s.stage = 4
                }
            }
            2 -> {
                s.timer -= dt
                if (s.timer <= 0f) {
                    b.reloading = false
                    if (s.retaliation) { stopRocket(); return }
                    s.stage = 1
                    s.timer = max(0.3f, settings.rocketInterval.value - 1.2f)
                }
            }
            3 -> {
                s.timer -= dt
                if (s.timer <= 0f) { s.shots = 0; s.stage = 1; s.timer = 0.6f; b.reloading = false }
            }
        }
    }

    fun requestFire() {
        val s = rocket ?: return
        val b = find(s.ownerId) ?: return
        if (s.stage == 4 || s.stage == 1) fire(b, s)
    }

    private fun fire(b: BuddySim, s: RocketSession) {
        val target = (s.targetId?.let { find(it) } ?: others(b).randomOrNull())?.takeIf { it !== b }
        val sz = b.sizePx(basePx)
        val tx: Float
        val ty: Float
        if (target != null) { tx = target.x; ty = target.y - target.sizePx(basePx) * 0.5f }
        else { tx = Random.nextFloat() * w; ty = Random.nextFloat() * h * 0.7f }
        b.facing = if (tx >= b.x) 1 else -1
        val from = Offset(b.x + b.facing * sz * 0.45f, b.y - sz * 0.5f)
        var to = Offset(tx, ty)
        val dist = max(50f, (to - from).getDistance())
        val eta = (dist / (basePx * 7f)).coerceIn(0.35f, 1.6f)
        var outcome = Outcome.Hit
        if (target != null) {
            val r = Random.nextFloat()
            val dodgeP = (0.22f + target.profile.traits.bravery * 0.15f + target.energy * 0.2f).coerceIn(0.2f, 0.7f)
            outcome = when {
                r < 0.08f -> Outcome.Catch
                r < 0.08f + dodgeP -> Outcome.Dodge
                else -> Outcome.Hit
            }
        }
        if (outcome == Outcome.Dodge) {
            val d = to - from
            to = Offset((from.x + d.x * 1.7f).coerceIn(0f, w), (from.y + d.y * 1.7f).coerceIn(0f, h))
        }
        projectiles.add(Projectile(from, to, eta, b.profile.id, target?.profile?.id, outcome))
        b.recoilT = 0.3f
        b.reloading = true
        s.shots++
        snd(Snd.Launch)
        say(b, "rocket_fire")
        burst(from.x, from.y, 10, listOf(Color(0xFFBBBBBB), Color(0xFFEEEEEE)), basePx * 1.2f, basePx * 0.1f, 0.8f)
        if (s.shots >= 12) {
            s.stage = 3; s.timer = 8f
            sayText(b, Lines.get("overheat", settings.lang()))
        } else {
            s.stage = 2; s.timer = 1.2f
        }
    }

    private fun updateProjectiles(dt: Float) {
        val iter = projectiles.iterator()
        while (iter.hasNext()) {
            val p = iter.next()
            p.t += dt
            val f = (p.t / p.eta).coerceIn(0f, 1f)
            p.pos = Offset(p.from.x + (p.to.x - p.from.x) * f, p.from.y + (p.to.y - p.from.y) * f)
            if (Random.nextFloat() < 0.8f) {
                burst(p.pos.x, p.pos.y, 1, listOf(Color(0xFFFFC107), Color(0xFFBDBDBD)), basePx * 0.3f, basePx * 0.07f, 0.5f)
            }
            val target = p.targetId?.let { find(it) }
            if (!p.reacted && f > 0.5f && target != null) { p.reacted = true; react(target, p) }
            if (f >= 1f) {
                iter.remove()
                explode(p.pos.x, p.pos.y)
                if (target != null && p.outcome != Outcome.Dodge) hitBy(target, p)
            }
        }
    }

    private fun react(t: BuddySim, p: Projectile) {
        if (t.act == Act.Sleep) { t.act = Act.Surprised; t.timer = 1f }
        when (p.outcome) {
            Outcome.Dodge -> { t.hop(this, 0.9f); say(t, "rocket_dodge") }
            Outcome.Catch -> { t.act = Act.Surprised; t.timer = 1.5f; say(t, "rocket_catch") }
            Outcome.Hit -> t.runAway(this, p.from.x)
        }
    }

    private fun hitBy(t: BuddySim, p: Projectile) {
        t.sootT = 6f
        t.act = Act.Fall
        t.timer = 2.2f
        t.frozenT = 0f
        t.energy = (t.energy - 0.1f).coerceAtLeast(0.05f)
        say(t, "rocket_hit")
        val owner = find(p.ownerId)
        if (owner != null) {
            if (Random.nextFloat() < 0.6f) say(owner, "laughAt", speak = false)
            val rel = relation(owner.profile.id, t.profile.id)
            rel.affinity = (rel.affinity - 0.1f).coerceIn(-1f, 1f)
            t.afterFallRevenge = owner.profile.id
        }
    }

    // ------------------------------------------------------------ gadgets
    fun triggerGadget(b: BuddySim, g: Gadget?) {
        val gad = g ?: Gadget.values().filter { it.implemented }.random()
        b.resetToIdle()
        b.act = Act.Backpack
        b.timer = 1.1f
        b.pending = Pending.Gadget
        b.pendingGadget = gad
        say(b, "backpack")
    }

    fun useGadget(b: BuddySim, g: Gadget) {
        b.act = Act.Gadget
        b.gadget = g
        b.gadgetT = 0f
        b.done = false
        b.pending = Pending.None
        val sz = b.sizePx(basePx)
        when (g) {
            Gadget.AnywhereDoor, Gadget.PortalGun -> {
                b.doorAt = Offset(b.x + b.facing * sz * 0.7f, b.y)
                b.doorKind = if (g == Gadget.PortalGun) 1 else 0
                say(b, "gadget"); snd(Snd.Ding)
            }
            Gadget.Jetpack -> {
                b.act = Act.Fly; b.flyKind = 1; b.flyT = 4.5f
                b.flyTx = sz + Random.nextFloat() * (w - 2 * sz)
                b.flyTy = h * (0.2f + Random.nextFloat() * 0.4f)
                say(b, "fly"); snd(Snd.Launch)
            }
            Gadget.MagicUmbrella -> {
                b.act = Act.Fly; b.flyKind = 2
                b.y = max(sz * 1.4f, b.y - sz * 2.5f)
                say(b, "gadget"); snd(Snd.Pop)
            }
            Gadget.BambooComputer -> say(b, "invent")
            Gadget.GiantHammer -> say(b, "hammer")
            Gadget.BubbleGun -> say(b, "bubbles")
            Gadget.ShrinkRay -> say(b, "gadget")
            else -> say(b, "gadget")
        }
    }

    private fun endGadget(b: BuddySim) {
        b.gadget = null
        b.act = Act.Idle
        b.timer = 1.2f
        b.alphaTarget = if (b.cloakT > 0f) 0.07f else 1f
    }

    private fun teleportRandom(b: BuddySim) {
        val all = plats + ("ground" to ground())
        val e = all.entries.toList().random()
        val r = e.value
        val sz = b.sizePx(basePx)
        val m = sz * 0.1f
        b.x = if (r.width > 2 * m) r.left + m + Random.nextFloat() * (r.width - 2 * m) else r.center.x
        b.y = r.top
        b.curId = e.key
        poof(b.x, b.y)
    }

    fun updateGadget(b: BuddySim, dt: Float) {
        val g = b.gadget ?: run { b.act = Act.Idle; return }
        val t = b.gadgetT
        val sz = b.sizePx(basePx)
        val hand = Offset(b.x + b.facing * sz * 0.4f, b.y - sz * 0.5f)
        when (g) {
            Gadget.AnywhereDoor, Gadget.PortalGun -> {
                if (t > 0.6f && !b.done) b.alphaTarget = 0f
                if (t > 1.1f && !b.done) {
                    b.done = true
                    poof(b.x, b.y); teleportRandom(b)
                    b.doorAt = Offset(b.x, b.y); b.alphaTarget = 1f; snd(Snd.Poof)
                }
                if (t > 2.4f) { b.doorAt = null; endGadget(b); say(b, "arrive") }
            }
            Gadget.TeleportWatch -> {
                if (t > 0.8f && !b.done) { b.done = true; snd(Snd.Poof); poof(b.x, b.y); teleportRandom(b) }
                if (t > 1.5f) { endGadget(b); say(b, "arrive") }
            }
            Gadget.BambooComputer -> {
                if (!b.done) { b.done = true; b.holoT = 5.5f }
                if (t > 5.5f) endGadget(b)
            }
            Gadget.MiniDrone -> {
                if (!b.done) { b.done = true; b.droneT = 9f }
                if (t > 3.5f) endGadget(b)
            }
            Gadget.InvisibilityCloak -> {
                if (t > 0.5f && !b.done) { b.done = true; b.cloakT = 5f; b.alphaTarget = 0.07f; poof(b.x, b.y); snd(Snd.Poof) }
                if (t > 1.2f) endGadget(b)
            }
            Gadget.LaserBlaster -> {
                if (t > 0.7f && !b.done) {
                    b.done = true
                    val tg = others(b).randomOrNull()
                    val to = if (tg != null) Offset(tg.x, tg.y - tg.sizePx(basePx) * 0.5f) else Offset(Random.nextFloat() * w, Random.nextFloat() * h * 0.6f)
                    b.facing = if (to.x >= b.x) 1 else -1
                    beams.add(Beam(hand, to, Color(0xFFFF1744), 0.5f))
                    burst(to.x, to.y, 12, listOf(Color(0xFFFF1744), Color(0xFFFFEB3B)), basePx * 2f, basePx * 0.06f, 0.5f)
                    snd(Snd.Zap)
                    tg?.let { if (it.act != Act.Frozen) { it.act = Act.Surprised; it.timer = 1.2f } }
                }
                if (t > 1.6f) endGadget(b)
            }
            Gadget.ShrinkRay -> {
                if (t > 0.8f && !b.done) {
                    b.done = true; b.scaleTarget = 0.5f; b.shrinkT = 9f
                    snd(Snd.Zap); say(b, "shrink")
                    beams.add(Beam(hand, Offset(b.x, b.y - sz * 0.4f), Color(0xFFAB47BC), 0.4f))
                }
                if (t > 1.6f) endGadget(b)
            }
            Gadget.GiantHammer -> {
                if (t > 0.9f && !b.done) {
                    b.done = true
                    snd(Snd.Hammer)
                    burst(b.x + b.facing * sz * 0.5f, b.y, 16, listOf(Color(0xFF8D6E63), Color(0xFFBCAAA4)), basePx * 2.2f, basePx * 0.08f, 0.6f, basePx * 3f)
                    for (o in others(b)) {
                        if (o.curId == b.curId && abs(o.x - b.x) < sz * 3f && o.act != Act.Frozen) {
                            o.act = Act.Fall; o.timer = 1.4f; say(o, "fall")
                        }
                    }
                }
                if (t > 1.9f) endGadget(b)
            }
            Gadget.BubbleGun -> {
                if (t < 2.8f && Random.nextFloat() < dt * 14f) {
                    particles.add(
                        Particle(hand.x, hand.y, b.facing * 50f + (Random.nextFloat() - 0.5f) * 40f, -60f - Random.nextFloat() * 40f,
                            2.5f, 2.5f, Color(0xFF81D4FA), basePx * (0.07f + Random.nextFloat() * 0.08f), 1, -20f)
                    )
                    if (Random.nextFloat() < 0.3f) snd(Snd.Bubble)
                }
                if (t > 3f) endGadget(b)
            }
            Gadget.FreezeRay -> {
                if (t > 0.7f && !b.done) {
                    b.done = true
                    val tg = others(b).randomOrNull()
                    if (tg != null) {
                        b.facing = if (tg.x >= b.x) 1 else -1
                        beams.add(Beam(hand, Offset(tg.x, tg.y - tg.sizePx(basePx) * 0.5f), Color(0xFF4FC3F7), 0.6f))
                        tg.resetToIdle(); tg.frozenT = 3.5f; tg.act = Act.Frozen
                        snd(Snd.Freeze); say(tg, "frozen")
                    } else {
                        beams.add(Beam(hand, Offset(hand.x + b.facing * sz * 2f, hand.y), Color(0xFF4FC3F7), 0.6f))
                        snd(Snd.Freeze)
                    }
                }
                if (t > 1.5f) endGadget(b)
            }
            Gadget.SuperJumpShoes -> {
                if (t > 0.8f && !b.done) {
                    b.done = true
                    b.superJumpT = 10f
                    b.gadget = null
                    b.hop(this, 2.6f)
                }
            }
            else -> if (t > 2f) endGadget(b)
        }
    }

    // ------------------------------------------------------------ buddy <-> buddy
    fun startSocial(a: BuddySim): Boolean {
        val cands = others(a).filter { it.act != Act.Frozen && it.act != Act.Fly && it.act != Act.Gadget }
        val p = cands.randomOrNull() ?: return false
        val rel = relation(a.profile.id, p.profile.id).rel()
        val kind = if (p.act == Act.Sleep) {
            listOf(SocialKind.Wake, SocialKind.Wake, SocialKind.Push).random()
        } else when (rel) {
            Rel.BestFriends -> listOf(SocialKind.HighFive, SocialKind.DanceTogether, SocialKind.Gift)
            Rel.Friends -> listOf(SocialKind.HighFive, SocialKind.Gift, SocialKind.DanceTogether)
            Rel.Playful -> listOf(SocialKind.Push, SocialKind.Steal, SocialKind.DanceTogether, SocialKind.HighFive)
            Rel.Rivals -> listOf(SocialKind.Argue, SocialKind.Push, SocialKind.Steal)
            Rel.Jealous -> listOf(SocialKind.Argue, SocialKind.Steal)
            Rel.Angry -> listOf(SocialKind.Argue, SocialKind.Steal)
        }.random()
        a.social = Social(kind, p.profile.id)
        a.act = Act.Approach
        a.timer = 14f
        return true
    }

    fun interact(a: BuddySim, p: BuddySim, kind: SocialKind) {
        val rel = relation(a.profile.id, p.profile.id)
        a.facing = if (p.x >= a.x) 1 else -1
        p.facing = -a.facing
        when (kind) {
            SocialKind.HighFive -> {
                a.act = Act.Wave; a.timer = 1.4f; p.act = Act.Wave; p.timer = 1.4f
                say(a, "highfive"); snd(Snd.Pop); rel.affinity += 0.08f
            }
            SocialKind.Wake -> {
                p.act = Act.Surprised; p.timer = 1.2f
                p.mood = if (rel.affinity < 0f) Mood.Angry else Mood.Happy
                a.act = Act.Laugh; a.timer = 1.4f
                say(a, "wake"); say(p, "woken", speak = false)
                rel.affinity -= 0.02f
            }
            SocialKind.Push -> {
                p.act = Act.Fall; p.timer = 2f
                a.act = Act.Laugh; a.timer = 2.2f
                say(a, "push"); say(p, "fall", speak = false); snd(Snd.Pop)
                rel.affinity -= 0.1f
                if (rel.affinity < -0.3f) p.afterFallRevenge = a.profile.id
            }
            SocialKind.DanceTogether -> {
                a.act = Act.Dance; a.timer = 4f; p.act = Act.Dance; p.timer = 4f
                say(a, "dance"); rel.affinity += 0.06f
            }
            SocialKind.Argue -> {
                a.act = Act.FoldArms; a.timer = 2.6f; p.act = Act.FoldArms; p.timer = 2.6f
                a.mood = Mood.Angry; p.mood = Mood.Angry; a.moodLock = 10f; p.moodLock = 10f
                say(a, "argue"); say(p, "argue", speak = false)
                rel.affinity -= 0.08f
            }
            SocialKind.Gift -> {
                a.act = Act.Wave; a.timer = 1.5f; p.act = Act.Surprised; p.timer = 1.5f
                p.mood = Mood.Happy
                say(a, "gift")
                burst(p.x, p.y - p.sizePx(basePx) * 1.1f, 10, listOf(Color(0xFFFFEB3B), Color(0xFFFF80AB)), basePx * 1.2f, basePx * 0.06f, 0.9f)
                rel.affinity += 0.1f
            }
            SocialKind.Steal -> {
                p.act = Act.Surprised; p.timer = 1.2f; p.mood = Mood.Angry
                say(a, "steal")
                a.social = null
                a.runAway(this, p.x)
                rel.affinity -= 0.05f
            }
        }
        rel.affinity = rel.affinity.coerceIn(-1f, 1f)
        a.social = null
    }

    // ------------------------------------------------------------ user touches
    fun userTouched(b: BuddySim) {
        b.lastTouch = System.currentTimeMillis()
        for (o in others(b)) {
            val r = relation(b.profile.id, o.profile.id)
            val extra = if (r.rel() == Rel.Jealous) 0.35f else 0f
            if (o.act != Act.Sleep && o.act != Act.Frozen && Random.nextFloat() < 0.12f + extra + o.profile.traits.swagger * 0.05f) {
                o.mood = Mood.Jealous; o.moodLock = 15f
                say(o, "jealous"); o.act = Act.FoldArms; o.timer = 2.5f
            }
        }
    }

    fun onTap(b: BuddySim, rx: Float, ry: Float) {
        if (!settings.touchOn.value || b.act == Act.Frozen) return
        val rk = rocket
        if (rk != null && rk.ownerId != b.profile.id) rk.targetId = b.profile.id
        userTouched(b)
        val now = System.currentTimeMillis()
        b.taps.add(now)
        b.taps.removeAll { now - it > 3000L }
        if (b.act == Act.Sleep) { b.act = Act.Surprised; b.timer = 1.2f; say(b, "woken"); return }
        if (b.taps.size >= 6) {
            b.act = Act.FoldArms; b.timer = 3f; b.mood = Mood.Angry; b.moodLock = 12f
            say(b, "irritated"); b.taps.clear(); return
        }
        when {
            ry < 0.32f -> { b.act = Act.Laugh; b.timer = 1.4f; b.mood = Mood.Happy; say(b, "tapped") }
            ry > 0.82f -> { b.hop(this, 0.5f); say(b, "tapped") }
            rx < 0.25f || rx > 0.75f -> { b.act = Act.Wave; b.timer = 1.6f; say(b, "highfive") }
            else -> { b.act = Act.Surprised; b.timer = 1.2f; say(b, "tapped") }
        }
        snd(Snd.Pop)
    }

    fun onDouble(b: BuddySim) {
        if (!settings.touchOn.value || b.act == Act.Frozen) return
        userTouched(b)
        b.act = Act.Dance; b.timer = 4f; b.mood = Mood.Excited
        say(b, "dance")
    }

    fun dropped(b: BuddySim) {
        val below = platformBelow(b.x, b.y)
        b.curId = below.first
        b.y = below.second.top
        b.act = Act.Surprised
        b.timer = 0.9f
        userTouched(b)
        val sz = b.sizePx(basePx)
        val near = others(b).firstOrNull { abs(it.x - b.x) < sz * 1.6f && abs(it.y - b.y) < sz * 1.2f }
        if (near != null && rocket == null) {
            val k = when (relation(b.profile.id, near.profile.id).rel()) {
                Rel.Rivals, Rel.Angry, Rel.Jealous -> SocialKind.Argue
                Rel.Playful -> SocialKind.DanceTogether
                else -> SocialKind.HighFive
            }
            interact(b, near, k)
        }
    }

    fun userAction(b: BuddySim, name: String) {
        if (rocket?.ownerId == b.profile.id && name != "rocket") return
        when (name) {
            "dance" -> { b.resetToIdle(); b.act = Act.Dance; b.timer = 5f; say(b, "dance") }
            "sleep" -> { b.resetToIdle(); b.act = Act.Sleep; b.timer = 12f; b.mood = Mood.Sleepy; say(b, "sleepy", speak = false) }
            "rocket" -> startRocket(b)
            "gadget" -> triggerGadget(b, null)
            "funny" -> {
                b.resetToIdle()
                when (Random.nextInt(4)) {
                    0 -> { b.act = Act.Laugh; b.timer = 2.5f; say(b, "laughAt") }
                    1 -> { b.act = Act.Cry; b.timer = 3f; say(b, "cry") }
                    2 -> { b.act = Act.Selfie; b.timer = 3f; say(b, "selfie") }
                    else -> { b.act = Act.Fall; b.timer = 1.8f; say(b, "fall") }
                }
            }
        }
    }
}
