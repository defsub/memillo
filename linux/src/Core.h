// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

#pragma once

#include <QHash>
#include <QJsonObject>
#include <QJsonValue>
#include <QObject>
#include <QPointer>
#include <functional>
#include <memory>

class Network;

/** The shared core, in Qt's terms: everything it says arrives on the thread this lives on. */
class Core : public QObject
{
    Q_OBJECT
public:
    /** `error` is empty when it went well; otherwise see memillo_say. */
    using Answer = std::function<void(const QJsonValue &value, const QJsonObject &error)>;

    explicit Core(QObject *parent = nullptr);
    ~Core() override;

    /** With the database in `folder`, made if need be. False if it can't be opened. */
    bool open(const QString &folder, const QString &token);
    bool isOpen() const { return m_core; }

    /** Does it at once. What can't be done, as when the note is gone, is only said in the log, without the text. */
    QJsonValue now(const QString &name, const QJsonObject &arguments = {});
    /** Asks once. No answer comes after cancel(), or once `receiver` is gone. */
    qint64 ask(const QString &name, const QJsonObject &arguments, QObject *receiver, Answer answer);
    /** The value now, then at each change. */
    qint64 follow(const QString &name, const QJsonObject &arguments, QObject *receiver, Answer answer);
    void cancel(qint64 id);

Q_SIGNALS:
    /** To be kept safe; empty is to be forgotten. */
    void tokenChanged(const QString &token);

private:
    struct Waiting {
        QPointer<QObject> receiver;
        Answer answer;
        bool once;
    };
    qint64 wait(QObject *receiver, Answer answer, bool once);
    void said(qint64 id, const QByteArray &value, const QByteArray &error);
    static void fetch(void *context, int64_t id, const char *request);
    static void say(void *context, int64_t id, const char *value, const char *error);

    void *m_core = nullptr;
    std::unique_ptr<Network> m_network;
    qint64 m_last = 0;
    QHash<qint64, Waiting> m_waiting;
};
