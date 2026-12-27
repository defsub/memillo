// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared

import app.cash.sqldelight.driver.native.NativeSqliteDriver
import app.memillo.shared.db.MemilloDb
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.runBlocking
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSISOLatin1StringEncoding
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import platform.Foundation.create
import platform.Foundation.dataWithContentsOfFile

/** With a database in files, as in the apps. */
@OptIn(ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)
class ScrubTest {
    private val folder = NSTemporaryDirectory() + "memillo-" + NSUUID().UUIDString

    /** The database's files that hold [text]. */
    private fun holding(text: String): List<String> = listOf("memillo.db", "memillo.db-wal").filter { name ->
        val data = NSData.dataWithContentsOfFile("$folder/$name") ?: return@filter false
        text in NSString.create(data, NSISOLatin1StringEncoding).toString()
    }

    @Test
    fun signingOutLeavesNoText() = runBlocking {
        NSFileManager.defaultManager.createDirectoryAtPath(folder, true, null, null)
        val driver = NativeSqliteDriver(
            MemilloDb.Schema,
            "memillo.db",
            onConfiguration = { it.copy(extendedConfig = it.extendedConfig.copy(basePath = folder)) },
        )
        val fake = Fake(driver)
        try {
            fake.open()
            fake.signIn()
            val note = fake.list()
            repeat(300) { fake.core.lists.addAgain(note, "coffee beans $it") }
            fake.core.saved()
            assertTrue(holding("coffee beans").isNotEmpty())
            fake.core.account.signOut()
            assertEquals(emptyList(), holding("coffee beans"))
            // And the database still works.
            fake.signIn()
            fake.list()
            fake.reopen()
            assertEquals(1, fake.state.unsent)
        } finally {
            fake.kill()
            driver.close()
            NSFileManager.defaultManager.removeItemAtPath(folder, null)
        }
    }
}
