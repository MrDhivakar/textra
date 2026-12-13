package com.dhiva404.textra.data

import com.dhiva404.textra.domain.AutomationScript
import com.dhiva404.textra.domain.ScriptJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Scripts live in the local settings table (works offline, no account). */
class AutomationRepository(private val repo: ProfileRepository) {
    private val _scripts = MutableStateFlow<List<AutomationScript>>(emptyList())
    val scripts: StateFlow<List<AutomationScript>> = _scripts
    @Volatile var loaded = false; private set

    suspend fun load() {
        _scripts.value = ScriptJson.fromJson(repo.setting(KEY)); loaded = true
    }

    private suspend fun persist(list: List<AutomationScript>) { _scripts.value = list; repo.putSetting(KEY, ScriptJson.toJson(list)) }

    suspend fun save(s: AutomationScript) {
        val cur = _scripts.value
        persist(if (cur.any { it.id == s.id }) cur.map { if (it.id == s.id) s else it } else cur + s)
    }
    suspend fun delete(id: String) = persist(_scripts.value.filterNot { it.id == id })
    suspend fun duplicate(id: String) {
        val s = _scripts.value.firstOrNull { it.id == id } ?: return
        persist(_scripts.value + s.copy(id = java.util.UUID.randomUUID().toString(), name = (s.name + " (copy)").take(40)))
    }
    fun find(id: String) = _scripts.value.firstOrNull { it.id == id }

    private companion object { const val KEY = "automation_scripts_v1" }
}
