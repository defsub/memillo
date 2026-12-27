// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.android

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.TextStyle
import app.memillo.android.ui.MemilloTheme
import app.memillo.android.ui.Tint
import app.memillo.shared.Core
import app.memillo.shared.Session
import app.memillo.shared.notes.Card
import kotlinx.coroutines.launch

private val LIST = stringPreferencesKey("list")
private val ITEM = ActionParameters.Key<String>("item")

/** A list on the home screen, to check items off there (APP-3). */
class ListWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val core = context.memillo.core()
        provideContent {
            val state by core.sync.state.collectAsState()
            val session by core.account.session.collectAsState()
            val chosen = currentState<Preferences>()[LIST]
            val lists = if (session == Session.None || state.user == "") emptyList() else core.lists()
            // The first, a pinned one if there is any, until one is chosen.
            val card = if (chosen == null) lists.firstOrNull() else lists.firstOrNull { it.note.id == chosen }
            GlanceTheme { if (card == null) Nothing() else Content(card) }
        }
    }

    @Composable
    private fun Nothing() {
        val context = LocalContext.current
        Column(
            GlanceModifier.fillMaxSize().cornerRadius(20.dp).background(GlanceTheme.colors.widgetBackground).padding(16.dp)
                .clickable(actionStartActivity(Intent(context, MainActivity::class.java))),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.glance.text.Text(context.getString(R.string.widget_nothing), style = TextStyle(GlanceTheme.colors.onSurfaceVariant, 14.sp))
        }
    }

    @Composable
    private fun Content(card: Card) {
        val context = LocalContext.current
        val color = card.member.color
        val paper = if (Tint.has(color)) ColorProvider(Tint.paper(color, false), Tint.paper(color, true)) else GlanceTheme.colors.widgetBackground
        val ink = GlanceTheme.colors.onSurface
        val quiet = GlanceTheme.colors.onSurfaceVariant
        Column(GlanceModifier.fillMaxSize().cornerRadius(20.dp).background(paper).padding(start = 12.dp, end = 4.dp, top = 4.dp)) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                androidx.glance.text.Text(
                    card.note.title.ifEmpty { context.getString(R.string.untitled) },
                    GlanceModifier.defaultWeight().clickable(actionStartActivity(MainActivity.toNote(context, card.note.id))).padding(vertical = 10.dp),
                    TextStyle(ink, 16.sp, FontWeight.Bold), maxLines = 1,
                )
                Image(
                    ImageProvider(R.drawable.ic_add), context.getString(R.string.add_item),
                    GlanceModifier.size(48.dp).padding(12.dp).clickable(actionStartActivity(AddActivity.toList(context, card.note.id))),
                    colorFilter = androidx.glance.ColorFilter.tint(GlanceTheme.colors.primary),
                )
            }
            if (card.open.isEmpty()) androidx.glance.text.Text(context.getString(R.string.all_done), style = TextStyle(quiet, 14.sp))
            LazyColumn(GlanceModifier.fillMaxWidth().defaultWeight()) {
                items(card.open.take(100), { it.id.hashCode().toLong() }) { row ->
                    Row(
                        GlanceModifier.fillMaxWidth().padding(start = if (row.sub) 22.dp else 0.dp, top = 8.dp, bottom = 8.dp, end = 8.dp)
                            .clickable(actionRunCallback<CheckItem>(actionParametersOf(ITEM to row.id))),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(ImageProvider(R.drawable.ic_box), context.getString(R.string.check), GlanceModifier.size(20.dp), colorFilter = androidx.glance.ColorFilter.tint(quiet))
                        Spacer(GlanceModifier.width(10.dp))
                        androidx.glance.text.Text(row.item.text, GlanceModifier.defaultWeight(), TextStyle(ink, 15.sp), maxLines = 2)
                    }
                }
            }
        }
    }

    companion object {
        suspend fun updateAll(context: Context) = ListWidget().updateAll(context)
    }
}

class CheckItem : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        context.memillo.core().lists.check(parameters[ITEM] ?: return, true)
        context.memillo.settle()
    }
}

class ListWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = ListWidget()
}

/** Which list a widget shows. */
class ChooseListActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val widget = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget)
        setResult(Activity.RESULT_CANCELED, result)
        if (widget == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()
        setContent {
            val core by produceState<Core?>(null) { value = memillo.core() }
            core?.let { core ->
                MemilloTheme(core) {
                    Scaffold(topBar = { TopAppBar({ Text(stringResource(R.string.widget_choose)) }) }) { padding ->
                        val lists = core.lists()
                        if (lists.isEmpty()) Text(stringResource(R.string.widget_nothing), Modifier.padding(padding).padding(16.dp))
                        LazyColumnOf(lists, Modifier.padding(padding)) { card ->
                            lifecycleScopeLaunch {
                                val id = GlanceAppWidgetManager(this@ChooseListActivity).getGlanceIdBy(widget)
                                updateAppWidgetState(this@ChooseListActivity, id) { it[LIST] = card.note.id }
                                ListWidget().update(this@ChooseListActivity, id)
                                setResult(Activity.RESULT_OK, result)
                                finish()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun lifecycleScopeLaunch(work: suspend () -> Unit) {
        memillo.scope.launch { work() }
    }
}

@Composable
private fun LazyColumnOf(lists: List<Card>, modifier: Modifier, choose: (Card) -> Unit) = LazyColumn(modifier) {
    items(lists, { it.note.id }) { card ->
        ListItem({ Text(card.note.title.ifEmpty { stringResource(R.string.untitled) }) }, Modifier.fillMaxWidth().clickable { choose(card) })
    }
}
