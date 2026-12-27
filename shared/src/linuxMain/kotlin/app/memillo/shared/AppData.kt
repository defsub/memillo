// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared

import app.memillo.shared.api.MemilloException
import app.memillo.shared.api.memilloJson
import app.memillo.shared.content.Block
import app.memillo.shared.content.RichText
import app.memillo.shared.content.Style
import app.memillo.shared.content.parseMarkdown
import app.memillo.shared.content.plainText
import app.memillo.shared.content.tick
import app.memillo.shared.lists.Added
import app.memillo.shared.lists.Line
import app.memillo.shared.model.Item
import app.memillo.shared.model.Kind
import app.memillo.shared.model.Version
import app.memillo.shared.notes.Card
import app.memillo.shared.notes.Editor
import app.memillo.shared.notes.Format
import app.memillo.shared.notes.Place
import app.memillo.shared.notes.Replacement
import app.memillo.shared.notes.Undo
import app.memillo.shared.notes.noteColors
import app.memillo.shared.settings.Settings
import app.memillo.shared.sync.State
import kotlin.concurrent.Volatile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** The arguments of a request. */
internal class Asked(val all: JsonObject) {
    private fun of(name: String) = requireNotNull(all[name]) { "\"$name\" is missing" }.jsonPrimitive

    fun text(name: String) = of(name).content
    fun textOr(name: String, other: String) = all[name]?.jsonPrimitive?.content ?: other
    fun on(name: String) = of(name).boolean
    fun number(name: String) = of(name).int
    fun time(name: String) = of(name).long
}

/** What linux/core/memillo.h says the core can be asked for, by name. */
internal class AppData(private val core: Core) {
    private val notes = core.notes
    private val lists = core.lists

    // What the app has to name again later. Only [now] uses them, and it's for one thread.
    private val editors = HashMap<Int, Editor>()
    private val undos = LinkedHashMap<Int, Undo>()
    private var last = 0

    @Volatile
    private var code: LinkCode? = null

    // --- At once ---

    fun now(name: String, a: Asked): JsonElement {
        fun id() = a.text("id")
        fun note() = a.text("note")
        fun item() = a.text("item")
        val answer: Any? = when (name) {
            "start" -> core.sync.start()
            "stop" -> core.sync.stop()
            "reconnected" -> core.sync.reconnected()
            "set" -> core.settings.update { memilloJson.decodeFromJsonElement(JsonObject(memilloJson.encodeToJsonElement(it).jsonObject + a.all)) }
            "dismiss" -> core.sync.notices.value.find { it.id == id() }?.let(core.sync::dismiss)
            "undo" -> undos.remove(a.number("undo"))?.undo()
            "keepAccount" -> core.account.keep()
            "cancelCode" -> code?.cancel()
            "colors" -> JsonArray(noteColors.map(::JsonPrimitive))

            "create" -> notes.create(if (a.text("kind") == "list") Kind.List else Kind.Text, a.textOr("label", ""))
            "dropIfEmpty" -> notes.dropIfEmpty(id())
            "pin" -> notes.pin(id(), a.on("on"))
            "color" -> notes.color(id(), a.text("color"))
            "archive" -> notes.archive(id(), a.on("on"))
            "trash" -> notes.trash(id())
            "restore" -> notes.restore(id())
            "delete" -> notes.delete(id())
            "emptyTrash" -> notes.emptyTrash()
            "label" -> notes.label(id(), a.text("label"), a.on("on"))
            "newLabel" -> notes.newLabel(a.text("name"))
            "renameLabel" -> notes.renameLabel(id(), a.text("name"))
            "deleteLabel" -> notes.deleteLabel(id())
            "share" -> notes.share(id(), a.text("user"))
            "unshare" -> notes.unshare(id(), a.text("user"))
            "leave" -> notes.leave(id())
            "setText" -> notes.setText(id(), a.text("text"))
            "tick" -> notes.state.value.rows.note(id())?.let { notes.setText(it.id, tick(it.body, a.number("line"), a.on("on"))) } ?: false
            "bringBack" -> notes.bringBack(id(), memilloJson.decodeFromJsonElement<Version>(a.all.getValue("version")))
            "toList" -> notes.toList(id())
            "toText" -> notes.toText(id())

            "add" -> added(lists.add(note(), a.text("text"), a.textOr("section", "")))
            "addAgain" -> lists.addAgain(note(), a.text("text"), a.textOr("section", ""))
            "addLines" -> lists.addLines(note(), a.text("text"), a.textOr("section", ""))
            "suggestions" -> suggestions(note(), a.text("typed"))
            "check" -> lists.check(item(), a.on("on"))
            "uncheckAll" -> lists.uncheckAll(note())
            "deleteChecked" -> lists.deleteChecked(note())
            "deleteItem" -> lists.delete(item())
            "setItemText" -> lists.setText(item(), a.text("text"))
            "setDue" -> lists.setDue(item(), a.text("day"))
            "setSection" -> lists.setSection(item(), a.text("section"))
            "move" -> lists.move(item(), a.number("index"), a.on("sub"))
            "nudge" -> lists.nudge(item(), a.on("down"))
            "indent" -> lists.indent(item(), a.on("on"))
            "addSection" -> lists.addSection(note(), a.text("name"))
            "renameSection" -> lists.renameSection(id(), a.text("name"))
            "deleteSection" -> lists.deleteSection(id())
            "moveSection" -> lists.moveSection(id(), a.number("index"))

            "remind" -> core.reminders.set(note(), a.textOr("item", ""), a.time("time"))
            "reminded" -> core.reminders.done(id())
            "snooze" -> core.reminders.snooze(id())
            "removeReminder" -> core.reminders.remove(id())

            "edit" -> {
                val editor = notes.editor(note(), if (a.text("field") == "title") Editor.Field.Title else Editor.Field.Text)
                editors[++last] = editor
                buildJsonObject {
                    put("editor", last)
                    put("text", editor.start)
                }
            }
            "typed" -> editors.getValue(a.number("editor")).typed(a.text("text"))
            "incoming" -> editors.getValue(a.number("editor")).incoming(notes.state.value, a.text("text"), a.number("start"), a.number("end"))?.let {
                buildJsonObject {
                    put("text", it.text)
                    put("start", it.start)
                    put("end", it.end)
                }
            }
            "endEdit" -> editors.remove(a.number("editor")).let { }
            "wrap" -> Format.wrap(a.text("text"), a.number("start"), a.number("end"), a.text("before"), a.textOr("after", a.text("before")))
            "prefix" -> Format.prefix(a.text("text"), a.number("start"), a.number("end"), a.text("mark"))
            "enter" -> Format.enter(a.text("text"), a.number("at"))
            "blocks" -> blocks(parseMarkdown(a.text("text")))
            else -> throw IllegalArgumentException("There's no \"$name\"")
        }
        return when (answer) {
            null, Unit -> JsonNull
            is JsonElement -> answer
            is String -> JsonPrimitive(answer)
            is Boolean -> JsonPrimitive(answer)
            is Number -> JsonPrimitive(answer)
            is Undo -> {
                undos[++last] = answer
                if (undos.size > 50) undos.remove(undos.keys.first())
                JsonPrimitive(last)
            }
            is Replacement -> buildJsonObject {
                put("start", answer.start)
                put("end", answer.end)
                put("text", answer.text)
                put("from", answer.from)
                put("to", answer.to)
            }
            else -> error("$name: ${answer::class}")
        }
    }

    private fun added(a: Added) = buildJsonObject {
        put(
            "added",
            when (a) {
                is Added.New -> "new"
                is Added.Unchecked -> "unchecked"
                is Added.There -> "there"
                Added.Nothing -> "nothing"
            },
        )
        if (a is Added.There) put("text", a.item.text)
    }

    private fun suggestions(note: String, typed: String) = buildJsonArray {
        val sections = notes.state.value.rows.sections(note)
        for (i in lists.suggestions(note, typed)) addJsonObject {
            put("key", i.id)
            put("text", i.text)
            put("checked", !i.deleted)
            put("section", sections.find { it.id == i.section }?.name ?: "")
        }
    }

    // --- With the server ---

    suspend fun answer(name: String, a: Asked): JsonElement {
        when (name) {
            "signIn" -> return signedIn(core.account.signIn(a.text("server"), a.text("user"), a.text("password"), a.textOr("passcode", ""), a.text("device")))
            "newCode" -> {
                val new = core.account.newCode(a.text("server"), a.text("device"))
                code = new
                return buildJsonObject {
                    put("server", new.server)
                    put("code", new.code)
                    put("url", new.url)
                }
            }
            "waitForCode" -> return signedIn(core.account.signIn(requireNotNull(code) { "newCode comes first" }))
            "replaceAccount" -> core.account.replace()
            "signOut" -> core.account.signOut()
            "refresh" -> core.sync.refresh()
            "saved" -> core.saved()
            "versions" -> return memilloJson.encodeToJsonElement(notes.versions(a.text("id")))
            "devices" -> return memilloJson.encodeToJsonElement(core.account.devices())
            "signOutDevice" -> core.account.devices().find { it.id == a.text("id") }?.let { core.account.signOut(it) }
            else -> throw IllegalArgumentException("There's no \"$name\"")
        }
        return JsonNull
    }

    private fun signedIn(s: SignedIn) = buildJsonObject {
        when (s) {
            SignedIn.Done -> put("signedIn", "done")
            SignedIn.NeedsPasscode -> put("signedIn", "needsPasscode")
            is SignedIn.WouldLose -> {
                put("signedIn", "wouldLose")
                put("user", s.user)
                put("unsent", s.unsent)
            }
        }
    }

    // --- Values to follow ---

    fun value(name: String, a: Asked): Flow<JsonElement> {
        val state = notes.state
        val flow: Flow<JsonElement> = when (name) {
            "session" -> core.account.session.map {
                buildJsonObject {
                    put("session", it.name)
                    put("server", core.account.server)
                    put("user", core.account.user?.name ?: "")
                }
            }
            "settings" -> core.settings.settings.map { allDefaults.encodeToJsonElement<Settings>(it) }
            "status" -> combine(core.sync.status, state) { s, now ->
                buildJsonObject {
                    put("offline", s.offline)
                    put("problem", s.problem?.toJson() ?: JsonNull)
                    put("unsaved", s.unsaved)
                    put("unsent", now.unsent)
                    put("loaded", now.loaded)
                }
            }
            "notices" -> combine(core.sync.notices, state) { all, now ->
                buildJsonArray {
                    for (n in all) addJsonObject {
                        put("key", n.id)
                        put("what", n.what.name)
                        put("note", n.note)
                        put("title", now.rows.note(n.note)?.title ?: "")
                        put("message", n.message)
                    }
                }
            }
            "labels" -> state.map { now ->
                buildJsonArray {
                    for (l in now.rows.labels) addJsonObject {
                        put("key", l.id)
                        put("name", l.name)
                    }
                }
            }
            "shelf" -> {
                val place = when (a.text("place")) {
                    "home" -> Place.Home
                    "reminders" -> Place.Reminders
                    "archive" -> Place.Archive
                    "trash" -> Place.Trash
                    "label" -> Place.Labeled(a.text("label"))
                    else -> throw IllegalArgumentException("There's no place \"${a.text("place")}\"")
                }
                state.map { now ->
                    val shelf = notes.shelf(now, place, a.textOr("query", ""))
                    buildJsonArray {
                        for (c in shelf.pinned) addJsonObject { card(c, true, now) }
                        for (c in shelf.others) addJsonObject { card(c, false, now) }
                    }
                }
            }
            "note" -> state.map { note(it, a.text("id")) }
            "alarms" -> state.map { now ->
                buildJsonArray {
                    for (r in core.reminders.due(now) + core.reminders.next(now)) addJsonObject {
                        put("key", r.id)
                        put("note", r.note)
                        put("time", r.time)
                        put("title", r.title)
                        put("text", r.text)
                    }
                }
            }
            else -> throw IllegalArgumentException("There's no \"$name\"")
        }
        return flow.conflate().distinctUntilChanged()
    }

    private fun JsonObjectBuilder.card(c: Card, pinnedPart: Boolean, now: State) {
        val n = c.note
        put("key", n.id)
        put("list", n.kind == Kind.List)
        put("title", n.title)
        put("color", c.member.color)
        put("pinned", c.member.pinned)
        put("pinnedPart", pinnedPart)
        put("archived", c.member.archived)
        put("trashed", n.trashed != 0L)
        put("mine", n.owner == now.user)
        put("text", if (n.body == "") "" else plainText(n.body.take(2_000)).trim().take(400))
        putJsonArray("items") {
            for (e in c.open.take(CARD_ITEMS)) addJsonObject {
                put("text", e.item.text.take(200))
                put("sub", e.sub)
            }
        }
        put("more", maxOf(0, c.open.size - CARD_ITEMS))
        put("checked", c.checked)
        put("labels", JsonArray(c.labels.map { JsonPrimitive(it.name) }))
        put("others", JsonArray(c.others.map(::JsonPrimitive)))
        put("reminder", c.reminder?.time ?: 0)
    }

    private fun note(now: State, id: String): JsonElement {
        val rows = now.rows
        val n = rows.note(id) ?: return JsonNull
        val member = rows.member(id)
        val reminders = rows.reminders(id)
        val contents = lists.contents(now, id)
        fun JsonObjectBuilder.item(i: Item, sub: Boolean) {
            put("key", i.id)
            put("head", false)
            put("text", i.text)
            put("checked", i.checked)
            put("sub", sub)
            put("parent", i.parent)
            put("due", i.due)
            put("section", i.section)
            val reminder = reminders.find { it.item == i.id }
            put("reminder", reminder?.time ?: 0)
            put("reminderId", reminder?.id ?: "")
        }
        return buildJsonObject {
            put("key", n.id)
            put("list", n.kind == Kind.List)
            put("title", n.title)
            put("body", n.body)
            put("color", member.color)
            put("pinned", member.pinned)
            put("archived", member.archived)
            put("trashed", n.trashed != 0L)
            put("owner", n.owner)
            put("mine", n.owner == now.user)
            put("members", JsonArray(n.members.map(::JsonPrimitive)))
            put("others", JsonArray((listOf(n.owner) + n.members - now.user).map(::JsonPrimitive)))
            put("changed", n.changed)
            put("labels", JsonArray(member.labels.filter { rows.label(it) != null }.map(::JsonPrimitive)))
            val reminder = reminders.find { it.item == "" }
            put("reminder", reminder?.time ?: 0)
            put("reminderId", reminder?.id ?: "")
            putJsonArray("sections") {
                for (s in rows.sections(id)) addJsonObject {
                    put("key", s.id)
                    put("name", s.name)
                }
            }
            putJsonArray("open") {
                for (line in contents.open) addJsonObject {
                    when (line) {
                        is Line.Head -> {
                            put("key", line.id)
                            put("head", true)
                            put("text", line.section.name)
                        }
                        is Line.Entry -> item(line.item, line.sub)
                    }
                }
            }
            putJsonArray("checked") { for (i in contents.checked) addJsonObject { item(i, i.parent != "") } }
        }
    }

    private companion object {
        const val CARD_ITEMS = 8

        /** So that the app sees every setting, not only those that were changed. */
        val allDefaults = kotlinx.serialization.json.Json { encodeDefaults = true }
    }
}

internal fun blocks(list: List<Block>): JsonArray = buildJsonArray { for (b in list) block(b) }

private fun JsonArrayBuilder.block(b: Block) = addJsonObject {
    fun items(items: List<Block.Entry>) = putJsonArray("items") {
        for (e in items) addJsonObject {
            put("blocks", blocks(e.blocks))
            put("line", e.checkbox?.line ?: -1)
            put("checked", e.checkbox?.checked ?: false)
        }
    }
    when (b) {
        is Block.Paragraph -> {
            put("type", "text")
            put("html", html(b.text))
        }
        is Block.Heading -> {
            put("type", "heading")
            put("level", b.level)
            put("html", html(b.text))
        }
        is Block.Code -> {
            put("type", "code")
            put("text", b.text)
        }
        Block.Rule -> put("type", "rule")
        is Block.Quote -> {
            put("type", "quote")
            put("blocks", blocks(b.blocks))
        }
        is Block.Bullets -> {
            put("type", "items")
            put("start", -1)
            items(b.items)
        }
        is Block.Numbers -> {
            put("type", "items")
            put("start", b.start)
            items(b.items)
        }
        is Block.Table -> {
            put("type", "table")
            put("columns", maxOf(b.head.size, b.rows.maxOfOrNull { it.size } ?: 0))
            put("align", JsonArray(b.align.map { JsonPrimitive(it.name) }))
            putJsonArray("rows") {
                for (row in listOf(b.head) + b.rows) add(JsonArray(row.map { JsonPrimitive(html(it)) }))
            }
        }
    }
}

/** Text for Qt, with only the tags made here: whatever the note has is escaped. */
internal fun html(rich: RichText): String = buildString {
    fun open(m: app.memillo.shared.content.Mark) = when (m.style) {
        Style.Strong -> "<b>"
        Style.Emphasis -> "<i>"
        Style.Strikethrough -> "<s>"
        Style.Code -> "<code>"
        Style.Link -> "<a href=\"${escape(m.link)}\">"
        Style.MissingPicture -> "<i>"
    }
    fun close(m: app.memillo.shared.content.Mark) = when (m.style) {
        Style.Strong -> "</b>"
        Style.Emphasis, Style.MissingPicture -> "</i>"
        Style.Strikethrough -> "</s>"
        Style.Code -> "</code>"
        Style.Link -> "</a>"
    }
    val marks = rich.marks.filter { it.start < it.end }
    // Closed and opened again wherever any begins or ends, so that they always nest.
    val cuts = (marks.flatMap { listOf(it.start, it.end) } + 0 + rich.text.length).distinct().sorted()
    for ((from, to) in cuts.zipWithNext()) {
        val on = marks.filter { it.start <= from && it.end >= to }.sortedWith(compareBy({ it.style != Style.Link }, { it.start }))
        on.forEach { append(open(it)) }
        append(escape(rich.text.substring(from, to)))
        on.asReversed().forEach { append(close(it)) }
    }
}

private fun escape(text: String) = buildString {
    for (c in text) when (c) {
        '&' -> append("&amp;")
        '<' -> append("&lt;")
        '>' -> append("&gt;")
        '"' -> append("&quot;")
        '\n' -> append("<br>")
        else -> append(c)
    }
}
