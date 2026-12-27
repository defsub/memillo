// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

#include "AppModel.h"

#include <KColorSchemeManager>
#include <KConfigGroup>
#include <KLocalizedString>
#include <KWindowStateSaver>
#include <QClipboard>
#include <QDateTime>
#include <QDesktopServices>
#include <QDir>
#include <QFile>
#include <QGuiApplication>
#include <QJSEngine>
#include <QJsonArray>
#include <QLocale>
#include <QNetworkInformation>
#include <QStandardPaths>
#include <QSysInfo>
#include <QUrl>
#include <algorithm>

using namespace Qt::StringLiterals;

namespace
{
/** MEMILLO_PROFILE=name has its own database and token, for trying things out. */
QString profile()
{
    return qEnvironmentVariable("MEMILLO_PROFILE");
}

/** What the desktop starts at sign-in. */
QString autostart()
{
    return QStandardPaths::writableLocation(QStandardPaths::GenericConfigLocation) + "/autostart/app.memillo.linux.desktop"_L1;
}

QList<QVariantMap> rowsOf(const QVariant &list)
{
    QList<QVariantMap> rows;
    for (const auto &row : list.toList()) {
        rows << row.toMap();
    }
    return rows;
}
}

AppModel::AppModel(QObject *parent)
    : QObject(parent)
    , m_keys(profile())
    , m_config(KSharedConfig::openStateConfig(profile().isEmpty() ? u"memillostaterc"_s : u"memillo-%1staterc"_s.arg(profile())))
    , m_place(u"home"_s)
    , m_showMenuBar(m_config->group(u"Window"_s).readEntry("MenuBar", false))
    , m_now(QDateTime::currentMSecsSinceEpoch())
{
    connect(&m_core, &Core::tokenChanged, this, [this](const QString &token) {
        m_keys.write(token);
    });
    connect(&m_keys, &Keys::failed, this, [this](const QString &error) {
        Q_EMIT message(i18n("The sign-in wasn’t saved, so you’ll have to sign in again next time: %1", error));
    });
    connect(&m_minute, &QTimer::timeout, this, [this] {
        m_now = QDateTime::currentMSecsSinceEpoch();
        Q_EMIT nowChanged();
    });
    m_minute.start(60'000);
    m_ringer.setSingleShot(true);
    connect(&m_ringer, &QTimer::timeout, this, &AppModel::ring);
    if (QNetworkInformation::loadBackendByFeatures(QNetworkInformation::Feature::Reachability)) {
        connect(QNetworkInformation::instance(), &QNetworkInformation::reachabilityChanged, this, [this](QNetworkInformation::Reachability now) {
            if (now == QNetworkInformation::Reachability::Online && m_core.isOpen()) {
                m_core.now(u"reconnected"_s);
            }
        });
    }
    open();
}

void AppModel::become(State state, const QString &trouble)
{
    m_state = state;
    m_trouble = trouble;
    Q_EMIT stateChanged();
}

void AppModel::open()
{
    if (m_core.isOpen()) {
        return;
    }
    become(Opening);
    m_keys.read([this](const QString &token, const QString &error) {
        // Not the same as having none: signing in again would hide what's wrong.
        if (error.isEmpty()) {
            opened(token);
        } else {
            become(Broken, i18n("The sign-in can’t be read from the wallet: %1", error));
        }
    });
}

template<typename T>
void AppModel::follow(const QString &name, T AppModel::*to, void (AppModel::*changed)())
{
    m_core.follow(name, {}, this, [this, to, changed](const QJsonValue &value, const QJsonObject &) {
        this->*to = value.toVariant().value<T>();
        Q_EMIT(this->*changed)();
    });
}

void AppModel::opened(const QString &token)
{
    QString folder = QStandardPaths::writableLocation(QStandardPaths::GenericDataLocation) + "/memillo"_L1;
    if (!profile().isEmpty()) {
        folder += u'-' + profile();
    }
    if (!m_core.open(folder, token)) {
        return become(Broken, i18n("The notes in %1 can’t be opened.", folder));
    }
    connect(this, &AppModel::settingsChanged, this, [this] {
        const QString theme = m_settings["theme"_L1].toString();
        KColorSchemeManager::instance()->activateSchemeId(theme == "Light"_L1 ? u"BreezeLight"_s : theme == "Dark"_L1 ? u"BreezeDark"_s : QString());
        layLines();
    });
    follow(u"settings"_s, &AppModel::m_settings, &AppModel::settingsChanged);
    follow(u"status"_s, &AppModel::m_status, &AppModel::statusChanged);
    follow(u"notices"_s, &AppModel::m_notices, &AppModel::noticesChanged);
    follow(u"labels"_s, &AppModel::m_labels, &AppModel::labelsChanged);
    m_core.follow(u"alarms"_s, {}, this, [this](const QJsonValue &value, const QJsonObject &) {
        m_alarms = value.toArray().toVariantList();
        ring();
    });
    m_core.follow(u"session"_s, {}, this, [this](const QJsonValue &value, const QJsonObject &) {
        m_session = value.toObject().toVariantMap();
        if (m_session["session"_L1] == "Open"_L1) {
            m_core.now(u"start"_s);
        } else if (m_session["session"_L1] == "None"_L1) {
            show({});
            go(u"home"_s);
        }
        Q_EMIT sessionChanged();
        if (m_state != Ready) {
            become(Ready);
        }
    });
    followShelf();
}

QVariant AppModel::run(const QString &name, const QVariantMap &arguments)
{
    return m_core.isOpen() ? m_core.now(name, QJsonObject::fromVariantMap(arguments)).toVariant() : QVariant();
}

void AppModel::ask(const QString &name, const QVariantMap &arguments, const QJSValue &answer)
{
    if (!m_core.isOpen()) {
        return;
    }
    m_core.ask(name, QJsonObject::fromVariantMap(arguments), this, [this, answer](const QJsonValue &value, const QJsonObject &error) {
        QJSEngine *engine = qjsEngine(this);
        if (!engine || !answer.isCallable()) {
            return;
        }
        const QJSValue result = answer.call({engine->toScriptValue(value.toVariant()), error.isEmpty() ? QJSValue(QJSValue::NullValue) : engine->toScriptValue(error.toVariantMap())});
        if (result.isError()) {
            qWarning() << result.toString() << result.property(u"lineNumber"_s).toInt();
        }
    });
}

// --- Going around ---

void AppModel::followShelf()
{
    if (!m_core.isOpen()) {
        return;
    }
    m_core.cancel(m_shelfFollowed);
    const bool named = QStringList{u"home"_s, u"reminders"_s, u"archive"_s, u"trash"_s}.contains(m_place);
    const QJsonObject where{{u"place"_s, named ? m_place : u"label"_s}, {u"label"_s, named ? QString() : m_place}, {u"query"_s, m_query}};
    m_shelfFollowed = m_core.follow(u"shelf"_s, where, this, [this](const QJsonValue &value, const QJsonObject &) {
        m_shelf.setRows(rowsOf(value.toVariant()));
        if (!m_shelved) {
            m_shelved = true;
            Q_EMIT shelvedChanged();
        }
    });
}

void AppModel::go(const QString &place)
{
    setQuery({});
    if (place == m_place) {
        return;
    }
    m_place = place;
    m_shelved = false;
    m_shelf.setRows({});
    Q_EMIT shelvedChanged();
    Q_EMIT placeChanged();
    followShelf();
}

void AppModel::setQuery(const QString &query)
{
    if (query == m_query) {
        return;
    }
    m_query = query;
    Q_EMIT queryChanged();
    followShelf();
}

void AppModel::leaving()
{
    if (!m_made.isEmpty()) {
        run(u"dropIfEmpty"_s, {{u"id"_s, m_made}});
        m_made.clear();
    }
}

void AppModel::show(const QString &id)
{
    if (id == m_noteId || !m_core.isOpen()) {
        return;
    }
    // The page first: its boxes save what was typed as they go.
    const QString last = m_noteId;
    m_noteId = id;
    if (id.isEmpty()) {
        Q_EMIT noteIdChanged();
    }
    if (last == m_made) {
        leaving();
    }
    m_core.cancel(m_noteFollowed);
    if (id.isEmpty()) {
        m_note.clear();
        m_lines.setRows({});
        Q_EMIT noteChanged();
    } else {
        followNote();
    }
}

void AppModel::followNote()
{
    m_noteFollowed = m_core.follow(u"note"_s, {{u"id"_s, m_noteId}}, this, [this, id = m_noteId](const QJsonValue &value, const QJsonObject &) {
        const bool first = m_note["key"_L1] != id;
        m_note = value.toObject().toVariantMap();
        layLines();
        // One that was just asked for has its page made now, when there's something to show.
        if (first) {
            Q_EMIT noteIdChanged();
        }
        Q_EMIT noteChanged();
    });
}

void AppModel::layLines()
{
    QList<QVariantMap> lines;
    const auto add = [&lines](QVariantMap line) {
        line.insert(u"kind"_s, line["head"_L1].toBool() ? u"section"_s : u"item"_s);
        lines << line;
    };
    std::ranges::for_each(rowsOf(m_note["open"_L1]), add);
    const auto checked = rowsOf(m_note["checked"_L1]);
    if (!checked.isEmpty()) {
        lines << QVariantMap{{u"key"_s, u"checked"_s}, {u"kind"_s, u"checkedHead"_s}, {u"count"_s, checked.size()}};
        if (!m_settings["hideChecked"_L1].toBool()) {
            std::ranges::for_each(checked, add);
        }
    }
    m_lines.setRows(lines);
}

void AppModel::create(const QString &kind)
{
    QString label;
    if (m_place == "reminders"_L1 || m_place == "archive"_L1 || m_place == "trash"_L1) {
        go(u"home"_s);
    } else if (m_place != "home"_L1) {
        label = m_place;
    }
    setQuery({});
    const QString id = run(u"create"_s, {{u"kind"_s, kind}, {u"label"_s, label}}).toString();
    if (id.isEmpty()) {
        return;
    }
    leaving();
    show(id);
    m_made = id;
}

void AppModel::step(int by)
{
    const int count = m_shelf.count();
    if (count == 0) {
        return;
    }
    const int at = m_shelf.find(m_noteId);
    const int to = at < 0 ? (by > 0 ? 0 : count - 1) : std::clamp(at + by, 0, count - 1);
    show(m_shelf.at(to)["key"_L1].toString());
}

// --- Reminders ---

void AppModel::ring()
{
    const qint64 now = QDateTime::currentMSecsSinceEpoch();
    qint64 next = 0;
    QSet<QString> due;
    for (const auto &each : std::as_const(m_alarms)) {
        const QVariantMap alarm = each.toMap();
        const QString key = alarm["key"_L1].toString();
        const qint64 time = alarm["time"_L1].toLongLong();
        if (time > now) {
            next = next == 0 ? time : std::min(next, time);
            continue;
        }
        due.insert(key);
        if (m_rung.value(key) != time) {
            m_rung.insert(key, time);
            Q_EMIT rang(alarm);
        }
    }
    const QStringList rung = m_rung.keys();
    for (const QString &key : rung) {
        if (!due.contains(key)) {
            m_rung.remove(key);
            Q_EMIT silenced(key);
        }
    }
    // Not longer than a minute: a timer stands still while the computer sleeps.
    if (next > 0) {
        m_ringer.start(int(std::clamp<qint64>(next - now, 1, 60'000)));
    } else {
        m_ringer.stop();
    }
}

bool AppModel::background() const
{
    return QFile::exists(autostart());
}

void AppModel::setBackground(bool on)
{
    if (on == background()) {
        return;
    }
    bool done = false;
    if (on) {
        QDir().mkpath(QFileInfo(autostart()).path());
        QFile file(autostart());
        done = file.open(QIODevice::WriteOnly)
            && file.write("[Desktop Entry]\nType=Application\nName=Memillo\nExec=memillo --background\nIcon=app.memillo.linux\nX-KDE-autostart-phase=2\n") > 0;
    } else {
        done = QFile::remove(autostart());
    }
    if (!done) {
        Q_EMIT message(i18n("%1 can’t be changed.", autostart()));
    }
    Q_EMIT backgroundChanged();
}

// --- The rest ---

void AppModel::setShowMenuBar(bool on)
{
    if (on == m_showMenuBar) {
        return;
    }
    m_showMenuBar = on;
    m_config->group(u"Window"_s).writeEntry("MenuBar", on);
    Q_EMIT showMenuBarChanged();
}

void AppModel::keepSize(QWindow *window)
{
    new KWindowStateSaver(window, m_config->group(u"Window"_s));
}

void AppModel::openLink(const QString &link)
{
    // Only to the web, mail and phones: a note, which others may write in, has no business with files here.
    const QUrl url(link);
    if (QStringList{u"https"_s, u"http"_s, u"mailto"_s, u"tel"_s}.contains(url.scheme())) {
        QDesktopServices::openUrl(url);
    } else {
        Q_EMIT message(i18n("Can’t open %1", link));
    }
}

void AppModel::copy(const QString &text)
{
    QGuiApplication::clipboard()->setText(text);
}

QString AppModel::words(const QVariantMap &error) const
{
    const QString kind = error["kind"_L1].toString();
    if (kind == "notAllowed"_L1) {
        return i18n("You’re not signed in anymore.");
    }
    if (kind == "unreachable"_L1) {
        return i18n("The server can’t be reached.");
    }
    if (kind == "refused"_L1) {
        return i18n("The server said: %1.", error["message"_L1].toString());
    }
    if (kind == "unreadable"_L1) {
        return i18n("That doesn’t look like a Memillo server.");
    }
    return error["message"_L1].toString();
}

QString AppModel::dayWords(const QString &day) const
{
    const QDate date = QDate::fromString(day, Qt::ISODate);
    if (!date.isValid()) {
        return day;
    }
    const QDate today = QDate::currentDate();
    switch (today.daysTo(date)) {
    case 0:
        return i18n("today");
    case 1:
        return i18n("tomorrow");
    case -1:
        return i18n("yesterday");
    }
    const QLocale locale;
    if (const auto days = today.daysTo(date); days > 0 && days < 7) {
        return locale.dayName(date.dayOfWeek());
    }
    return date.year() == today.year() ? locale.toString(date, i18nc("A day of this year, as QLocale takes it", "ddd d MMM")) : locale.toString(date, QLocale::ShortFormat);
}

QString AppModel::timeWords(qint64 time) const
{
    const QDateTime when = QDateTime::fromMSecsSinceEpoch(time);
    return i18nc("A day, and a time", "%1 at %2", dayWords(when.date().toString(Qt::ISODate)), QLocale().toString(when.time(), QLocale::ShortFormat));
}

bool AppModel::isPast(const QString &day) const
{
    return QDate::fromString(day, Qt::ISODate) < QDate::currentDate();
}

QString AppModel::deviceName() const
{
    return i18nc("A computer's name, and what it runs", "%1 (Linux)", QSysInfo::machineHostName());
}
