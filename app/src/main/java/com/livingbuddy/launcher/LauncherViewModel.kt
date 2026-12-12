package com.livingbuddy.launcher

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class LauncherViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("buddy_prefs", Context.MODE_PRIVATE)
    val settings = BuddySettings(prefs)
    val world = BuddyWorld(settings)
    private val speaker = Speaker(app)
    private val dao = BuddyDb.get(app).dao()
    private val installId: String = prefs.getString("installId", null) ?: UUID.randomUUID().toString().also {
        prefs.edit().putString("installId", it).apply()
    }

    var apps by mutableStateOf<List<AppInfo>>(emptyList()); private set

    /** True only while the launcher (Home Screen) is on screen. Drives pausing the render loop. */
    var homeVisible by mutableStateOf(false)
        private set

    var menuTarget by mutableStateOf<String?>(null)   // action menu (after 3 s hold)
    var chatTarget by mutableStateOf<String?>(null)   // chat sheet
    var panelOpen by mutableStateOf(false)

    init {
        world.onSpeak = { sim, text -> speakFor(sim, text) }
        world.onSound = { s ->
            val extra = if (s == Snd.Boom || s == Snd.Launch) settings.rocketSound.value else 1f
            SoundFx.play(s, settings.volume.value * extra)
        }
        speaker.onTalking = { id, on -> world.find(id)?.talking = on }
    }

    fun setHomeVisible(v: Boolean) {
        homeVisible = v
        if (!v) speaker.stop()
    }

    fun refreshApps() {
        viewModelScope.launch {
            apps = withContext(Dispatchers.Default) { AppRepository.load(getApplication()) }
        }
    }

    private fun speakFor(sim: BuddySim, text: String) {
        if (!homeVisible || !settings.voiceOn.value || settings.quiet.value) return
        val moodPitch = when (sim.mood) {
            Mood.Excited, Mood.Happy -> 0.1f
            Mood.Sleepy, Mood.Sad -> -0.15f
            Mood.Angry -> -0.1f
            else -> 0f
        }
        val moodRate = when (sim.mood) {
            Mood.Excited -> 0.1f
            Mood.Sleepy, Mood.Lazy -> -0.2f
            else -> 0f
        }
        speaker.speak(
            text, settings.lang(),
            sim.profile.pitch * settings.pitch(sim.profile.id) + moodPitch,
            sim.profile.rate + moodRate,
            settings.volume.value, sim.profile.id,
        )
    }

    fun chat(buddyId: String, text: String) {
        val b = world.find(buddyId) ?: return
        val msg = text.trim()
        if (msg.isEmpty()) return
        viewModelScope.launch {
            val mem = settings.memoryOn.value
            val extracted = if (mem) MemoryRules.extractName(msg) else null
            if (extracted != null) dao.put(MemoryItem("userName", extracted))
            val name = extracted ?: if (mem) dao.get("userName") else null
            val hist = if (mem) dao.recent(buddyId, 6).reversed() else emptyList()
            if (mem) dao.addChat(ChatMsg(0, buddyId, "user", msg, System.currentTimeMillis()))
            val reply = withContext(Dispatchers.IO) {
                BuddyAi.reply(
                    b.profile, b.mood, settings.lang(), msg, name, hist,
                    settings.backendUrl.value, installId, settings.aiOn.value,
                )
            }
            world.userTouched(b)
            world.sayText(b, reply.text)
            applyEmotion(b, reply.emotion)
            applyGesture(b, reply.gesture)
            if (mem) {
                dao.addChat(ChatMsg(0, buddyId, "assistant", reply.text, System.currentTimeMillis()))
                dao.trim(200)
            }
        }
    }

    private fun applyEmotion(b: BuddySim, e: String) {
        val m = Mood.values().firstOrNull { it.name.equals(e, ignoreCase = true) } ?: return
        b.mood = m
        b.moodLock = 10f
    }

    private fun applyGesture(b: BuddySim, g: String) {
        when (g.lowercase()) {
            "dance" -> world.userAction(b, "dance")
            "sleep" -> world.userAction(b, "sleep")
            "gadget" -> world.userAction(b, "gadget")
            "rocket" -> world.userAction(b, "rocket")
            "wave" -> { b.act = Act.Wave; b.timer = 1.8f }
            "laugh" -> { b.act = Act.Laugh; b.timer = 2f }
            "angry" -> { b.act = Act.FoldArms; b.timer = 2.5f }
        }
    }

    fun clearMemory() { viewModelScope.launch { dao.clearMemory() } }
    fun clearChats() { viewModelScope.launch { dao.clearChats() } }

    override fun onCleared() {
        speaker.shutdown()
        super.onCleared()
    }
}
