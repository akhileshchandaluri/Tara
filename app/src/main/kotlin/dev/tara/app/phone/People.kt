package dev.tara.app.phone

import android.Manifest.permission.READ_CONTACTS
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
import android.provider.ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY
import android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER
import android.provider.ContactsContract.CommonDataKinds.Phone.STARRED
import dev.tara.engine.Names
import dev.tara.engine.Person
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Names and numbers from the address book, held in memory only and only while Tara is allowed to see them. */
class People(private val context: Context, private val scope: CoroutineScope) {
    private val state = MutableStateFlow<List<Person>>(emptyList())
    val list: StateFlow<List<Person>> get() = state
    val allowed get() = context.checkSelfPermission(READ_CONTACTS) == PERMISSION_GRANTED
    private var watching = false
    private var job: Job? = null

    init { refresh(0) }

    fun refresh(wait: Long = 0) {
        if (!allowed) { state.value = emptyList(); return }
        if (!watching) {
            watching = true
            context.contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, object : ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(self: Boolean) = refresh(1500) })
        }
        job?.cancel()
        job = scope.launch { delay(wait); state.value = withContext(Dispatchers.IO) { runCatching { read() }.getOrDefault(emptyList()) } }
    }

    /** Loads the list now if it isn't there yet, for the first request after contacts were allowed. */
    suspend fun ready() { if (allowed && state.value.isEmpty()) state.value = withContext(Dispatchers.IO) { runCatching { read() }.getOrDefault(emptyList()) } }

    private fun read(): List<Person> {
        class Card(val name: String) { val numbers = LinkedHashMap<String, String>(); var starred = false }
        val out = LinkedHashMap<Long, Card>()
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI, arrayOf(ContactsContract.CommonDataKinds.Phone.CONTACT_ID, DISPLAY_NAME, NUMBER, STARRED, IS_SUPER_PRIMARY), null, null, "$IS_SUPER_PRIMARY DESC, $DISPLAY_NAME"
        )?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1)?.trim().orEmpty()
                val number = c.getString(2)?.trim().orEmpty()
                if (name.isEmpty() || number.isEmpty()) continue
                val card = out.getOrPut(c.getLong(0)) { Card(name) }
                card.numbers.putIfAbsent(number.filter { it.isDigit() }.takeLast(10), number)
                if (c.getInt(3) == 1) card.starred = true
            }
        }
        return out.values.map { Person(it.name, it.numbers.values.toList(), it.starred) }
    }

    /** People whose name fits [who], best first. */
    fun find(who: String): List<Person> {
        val exact = state.value.filter { Names.plain(it.name) == Names.plain(who) }
        if (exact.isNotEmpty()) return exact
        val ranked = Names.rank(who, state.value, .75) { it.name }
        val top = ranked.firstOrNull() ?: return emptyList()
        return ranked.filter { it.score >= top.score - .04 }.map { it.item }.take(6)
    }
}
