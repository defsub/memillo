// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared.db

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The database. Writes run one at a time, in the order asked for, off the caller's thread. */
internal class Store(private val driver: SqlDriver, private val scope: CoroutineScope, dispatcher: CoroutineDispatcher) {
    private val db = MemilloDb(driver)
    private val inOrder = dispatcher.limitedParallelism(1)

    /** True while the last write failed: the disk is full, most likely. */
    val failing = MutableStateFlow(false)

    fun value(name: String): String? = db.valueQueries.get(name).executeAsOneOrNull()

    fun putValue(name: String, value: String) {
        db.valueQueries.put(name, value)
    }

    fun deleteValue(name: String) {
        db.valueQueries.delete(name)
    }

    /** Every kept row's kind and JSON. */
    fun kept(each: (kind: String, json: String) -> Unit) {
        val parts = StringBuilder()
        var last: Pair<String, String>? = null
        for (row in db.keptQueries.all().executeAsList()) {
            val key = row.kind to row.id
            if (key != last) {
                last?.let { each(it.first, parts.toString()) }
                parts.clear()
                last = key
            }
            parts.append(row.json)
        }
        last?.let { each(it.first, parts.toString()) }
    }

    fun putKept(kind: String, id: String, note: String, json: String) {
        db.keptQueries.delete(kind, id)
        json.chunked(PART).forEachIndexed { n, part -> db.keptQueries.put(kind, id, n.toLong(), note, part) }
    }

    fun deleteKept(note: String) {
        db.keptQueries.deleteNote(note)
    }

    fun deleteAllKept() {
        db.keptQueries.deleteAll()
    }

    /** The queue in order: numbers and JSON. */
    fun queue(): List<Pair<Long, String>> =
        db.queueQueries.all().executeAsList().groupBy({ it.n }, { it.json }).map { (n, parts) -> n to parts.joinToString("") }

    fun putQueued(n: Long, json: String) {
        db.queueQueries.delete(n)
        json.chunked(PART).forEachIndexed { i, part -> db.queueQueries.put(n, i.toLong(), part) }
    }

    fun deleteQueued(n: Long) {
        db.queueQueries.delete(n)
    }

    fun deleteQueue() {
        db.queueQueries.deleteAll()
    }

    /** Runs [change] later, as one transaction, and [after] if that worked. */
    fun write(after: () -> Unit = {}, change: Store.() -> Unit) {
        scope.launch(inOrder) {
            try {
                db.transaction { change() }
                after()
                failing.value = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failing.value = true
            }
        }
    }

    /** Runs [work] after the writes already asked for, as one transaction, and waits for it. */
    suspend fun <T> run(work: Store.() -> T): T = withContext(inOrder) { db.transactionWithResult { work() } }

    /** Removes the text of deleted rows from the files too: SQLite only marks its place as free, and its log keeps a copy. */
    suspend fun scrub() = withContext(inOrder) {
        try {
            driver.execute(null, "VACUUM", 0)
            driver.executeQuery(null, "PRAGMA wal_checkpoint(TRUNCATE)", { QueryResult.Value(it.next().value) }, 0)
            Unit
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The rows are gone all the same; what's left is overwritten in time.
        }
    }

    private companion object {
        /** In characters, of at most 3 bytes, and Android's limit is 2 MB. */
        const val PART = 500_000
    }
}
