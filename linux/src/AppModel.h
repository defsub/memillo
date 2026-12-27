// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

#pragma once

#include "Core.h"
#include "Keys.h"
#include "RowsModel.h"

#include <KSharedConfig>
#include <QHash>
#include <QJSValue>
#include <QTimer>
#include <QVariantMap>
#include <QWindow>
#include <qqmlregistration.h>

/** The core for the pages: what it says as properties, where the app is, and the reminders. */
class AppModel : public QObject
{
    Q_OBJECT
    QML_ELEMENT
    QML_SINGLETON
    Q_PROPERTY(State state READ state NOTIFY stateChanged)
    /** Why the notes can't be opened. */
    Q_PROPERTY(QString trouble READ trouble NOTIFY stateChanged)
    // As memillo_follow has them.
    Q_PROPERTY(QVariantMap session READ session NOTIFY sessionChanged)
    Q_PROPERTY(QVariantMap settings READ settings NOTIFY settingsChanged)
    Q_PROPERTY(QVariantMap status READ status NOTIFY statusChanged)
    Q_PROPERTY(QVariantList notices READ notices NOTIFY noticesChanged)
    Q_PROPERTY(QVariantList labels READ labels NOTIFY labelsChanged)

    /** home, reminders, archive, trash, or a label's id. */
    Q_PROPERTY(QString place READ place NOTIFY placeChanged)
    Q_PROPERTY(QString query READ query WRITE setQuery NOTIFY queryChanged)
    Q_PROPERTY(RowsModel *shelf READ shelf CONSTANT)
    /** False until the cards of this place are there. */
    Q_PROPERTY(bool shelved READ shelved NOTIFY shelvedChanged)

    /** The open note's id, or empty; and the note, which is empty if it's gone. */
    Q_PROPERTY(QString noteId READ noteId NOTIFY noteIdChanged)
    Q_PROPERTY(QVariantMap note READ note NOTIFY noteChanged)
    /**
     * The lines of the open list, each with a "kind": section, or item; then, if there are any, checkedHead with
     * "count", and the checked items, unless they're hidden.
     */
    Q_PROPERTY(RowsModel *lines READ lines CONSTANT)

    Q_PROPERTY(bool showMenuBar READ showMenuBar WRITE setShowMenuBar NOTIFY showMenuBarChanged)
    /** Starts when the user signs in to the computer, without a window, and stays when the window is closed. */
    Q_PROPERTY(bool background READ background WRITE setBackground NOTIFY backgroundChanged)
    /** Changes with the minute, for what says "today". */
    Q_PROPERTY(qint64 now READ now NOTIFY nowChanged)
public:
    enum State { Opening, Broken, Ready };
    Q_ENUM(State)

    explicit AppModel(QObject *parent = nullptr);

    State state() const { return m_state; }
    QString trouble() const { return m_trouble; }
    QVariantMap session() const { return m_session; }
    QVariantMap settings() const { return m_settings; }
    QVariantMap status() const { return m_status; }
    QVariantList notices() const { return m_notices; }
    QVariantList labels() const { return m_labels; }
    QString place() const { return m_place; }
    QString query() const { return m_query; }
    void setQuery(const QString &query);
    RowsModel *shelf() { return &m_shelf; }
    bool shelved() const { return m_shelved; }
    QString noteId() const { return m_noteId; }
    QVariantMap note() const { return m_note; }
    RowsModel *lines() { return &m_lines; }
    bool showMenuBar() const { return m_showMenuBar; }
    void setShowMenuBar(bool on);
    bool background() const;
    void setBackground(bool on);
    qint64 now() const { return m_now; }

    /** Reads the token and opens the core; again after Broken. */
    Q_INVOKABLE void open();
    /** As memillo_do. */
    Q_INVOKABLE QVariant run(const QString &name, const QVariantMap &arguments = {});
    /** As memillo_ask; `answer` is called with the value and the error, which is null if it went well. */
    Q_INVOKABLE void ask(const QString &name, const QVariantMap &arguments, const QJSValue &answer);

    Q_INVOKABLE void go(const QString &place);
    /** Opens a note beside the shelf, or none. */
    Q_INVOKABLE void show(const QString &id);
    /** Makes a note of this kind here, and opens it. If it's left empty, it goes. */
    Q_INVOKABLE void create(const QString &kind);
    Q_INVOKABLE bool isNew(const QString &id) const { return !id.isEmpty() && id == m_made; }
    /** The next or the last note on the shelf. */
    Q_INVOKABLE void step(int by);

    Q_INVOKABLE void openLink(const QString &link);
    Q_INVOKABLE void copy(const QString &text);
    Q_INVOKABLE void keepSize(QWindow *window);
    /** Before the app ends: an empty note that was just made isn't kept. */
    Q_INVOKABLE void leaving();

    /** What an error is to the user. */
    Q_INVOKABLE QString words(const QVariantMap &error) const;
    /** Such as "today at 18:00". */
    Q_INVOKABLE QString timeWords(qint64 time) const;
    Q_INVOKABLE QString dayWords(const QString &day) const;
    Q_INVOKABLE bool isPast(const QString &day) const;
    Q_INVOKABLE QString deviceName() const;

Q_SIGNALS:
    void stateChanged();
    void sessionChanged();
    void settingsChanged();
    void statusChanged();
    void noticesChanged();
    void labelsChanged();
    void placeChanged();
    void queryChanged();
    void shelvedChanged();
    void noteIdChanged();
    void noteChanged();
    void showMenuBarChanged();
    void backgroundChanged();
    void nowChanged();
    void message(const QString &text);
    /** A reminder's time has come: {"key", "note", "time", "title", "text"}. */
    void rang(const QVariantMap &alarm);
    /** It was dealt with, here or elsewhere. */
    void silenced(const QString &key);

private:
    void opened(const QString &token);
    void become(State state, const QString &trouble = {});
    template<typename T>
    void follow(const QString &name, T AppModel::*to, void (AppModel::*changed)());
    void followShelf();
    void followNote();
    void layLines();
    void ring();

    State m_state = Opening;
    QString m_trouble;
    Keys m_keys;
    KSharedConfig::Ptr m_config;
    QVariantMap m_session;
    QVariantMap m_settings;
    QVariantMap m_status;
    QVariantList m_notices;
    QVariantList m_labels;
    QString m_place;
    QString m_query;
    RowsModel m_shelf;
    bool m_shelved = false;
    qint64 m_shelfFollowed = 0;
    QString m_noteId;
    QString m_made;
    QVariantMap m_note;
    qint64 m_noteFollowed = 0;
    RowsModel m_lines;
    bool m_showMenuBar;
    qint64 m_now;
    QTimer m_minute;
    QTimer m_ringer;
    QVariantList m_alarms;
    /** What rang and wasn't dealt with, and for what time. */
    QHash<QString, qint64> m_rung;
    // Last, so that it's closed first: nothing is said to what's gone.
    Core m_core;
};
