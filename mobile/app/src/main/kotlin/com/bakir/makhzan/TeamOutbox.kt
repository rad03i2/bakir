package com.bakir.makhzan

import android.content.Context
import com.bakir.makhzan.core.cloud.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Private app storage; only the original signed-in account can drain its own messages. */
class TeamOutbox(context: Context) {
    private val prefs = context.getSharedPreferences("team_outbox", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private fun key(user: String, id: String) = "$user:$id"
    private fun entries(user: String): List<JSONObject> = prefs.all.filterKeys { it.startsWith("$user:") }.values
        .mapNotNull { try { JSONObject(it as String) } catch (_: Exception) { null } }.sortedBy { it.getString("at") }
    fun cursor(user: String): String? = prefs.getString("cursor-$user", null)
    fun cursor(user: String, value: String) { prefs.edit().putString("cursor-$user",value).apply() }
    fun queue(user: String, id: String, peer: String?, text: String) {
        val value = JSONObject().put("id", id).put("peer", peer ?: "").put("body", text).put("at", Instant.now().toString())
        check(prefs.edit().putString(key(user,id),value.toString()).commit()) { "تعذّر حفظ الرسالة" }
    }
    fun pending(user: String, peer: String?): List<TeamMessage> = entries(user).filter { it.getString("peer") == (peer ?: "") }.map {
        val at = it.getString("at")
        val local = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.of("Asia/Baghdad")).format(Instant.parse(at))
        TeamMessage(it.getString("id"),user,"أنت",it.getString("body"),local,at,true)
    }
    suspend fun flush(user: String, cloud: ICloud, stillSignedIn: () -> Boolean) = lock.withLock {
        for (e in entries(user)) {
            if (!stillSignedIn()) break
            try {
                cloud.sendTeamMessage(e.getString("id"),e.getString("peer").ifBlank { null },e.getString("body"))
                prefs.edit().remove(key(user,e.getString("id"))).commit()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: CloudException) { if (e.kind == CloudErrorKind.Forbidden || e.kind == CloudErrorKind.Invalid) continue else break }
        }
    }
}
